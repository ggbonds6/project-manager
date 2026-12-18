package com.pmgt.module.ai.draft;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pmgt.common.exception.BizException;
import com.pmgt.module.ai.capability.AiCapabilityPolicy;
import com.pmgt.module.ai.dto.AiDraftVO;
import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.ai.mapper.AiAgentDraftMapper;
import com.pmgt.module.log.service.OperationLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * AI 写操作草稿：起草 → 人工确认 → 落库。
 *
 * <h2>为什么坚持"草稿 + 确认"</h2>
 * 审计场景里"金额被 AI 改错且无人察觉"的代价远高于多点一次确认；而且只有草稿才能展示 diff
 * （改了什么、依据哪份附件第几页），用户才敢用。
 *
 * <h2>状态机</h2>
 * {@code DRAFT → CONFIRMED | REJECTED | EXPIRED}，只前进不回退；
 * 确认用**条件更新**（WHERE status='DRAFT'）保证幂等——重复点确认不会写两条数据。
 */
@Service
public class AiAgentDraftService {

    private static final Logger log = LoggerFactory.getLogger(AiAgentDraftService.class);

    private final AiAgentDraftMapper draftMapper;
    private final DraftActionRegistry actionRegistry;
    private final AiCapabilityPolicy capability;
    private final OperationLogService operationLogService;
    private final ObjectMapper json = new ObjectMapper();

    /**
     * 草稿有效期（天）：超期未确认自动置 EXPIRED。
     *
     * <p>为什么要有过期：草稿是"待办"，长期不处理会无限堆积，而其中的金额/日期
     * 早就与现状不符——让人对着过期草稿点确认，比没有草稿更危险。
     */
    @org.springframework.beans.factory.annotation.Value("${ai.draft.expire-days:7}")
    private int expireDays = 7;

    public AiAgentDraftService(AiAgentDraftMapper draftMapper, DraftActionRegistry actionRegistry,
                               AiCapabilityPolicy capability, OperationLogService operationLogService) {
        this.draftMapper = draftMapper;
        this.actionRegistry = actionRegistry;
        this.capability = capability;
        this.operationLogService = operationLogService;
    }

    /** 创建草稿（由写工具调用，不直接落业务表）。 */
    public AiAgentDraft create(String agentKey, String conversationId, Long projectId, String action,
                               Map<String, Object> payload, Map<String, Object> evidence,
                               Long userId, Set<String> roles) {
        AiCapabilityPolicy.WriteAction spec = capability.writeAction(action);
        if (spec == null) {
            throw new BizException(400, "动作未登记，禁止创建草稿：" + action);
        }
        if (roles != null && !roles.isEmpty()
                && spec.requiredRoles().stream().noneMatch(roles::contains)) {
            throw new BizException(403, "当前角色无权起草该动作：" + action);
        }
        AiAgentDraft d = new AiAgentDraft();
        d.setDraftId("d-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        d.setAgentKey(StringUtils.hasText(agentKey) ? agentKey : "pm");
        d.setConversationId(conversationId);
        d.setProjectId(projectId);
        d.setEntityType(spec.entityType());
        d.setAction(action);
        d.setStatus(AiAgentDraft.DRAFT);
        d.setCreateUser(userId == null ? null : String.valueOf(userId));
        d.setCreateTime(LocalDateTime.now());
        try {
            d.setPayloadJson(json.writeValueAsString(payload == null ? Map.of() : payload));
            d.setEvidenceJson(evidence == null ? null : json.writeValueAsString(evidence));
        } catch (Exception e) {
            throw new BizException(500, "草稿序列化失败：" + e.getMessage());
        }
        draftMapper.insert(d);
        log.info("[ai-draft] 创建 draftId={} action={} project={} user={}",
                d.getDraftId(), action, projectId, userId);
        return d;
    }

    public List<AiDraftVO> list(Long projectId, String status, int limit) {
        expireStale();
        LambdaQueryWrapper<AiAgentDraft> qw = new LambdaQueryWrapper<AiAgentDraft>()
                .orderByDesc(AiAgentDraft::getId)
                .last("FETCH FIRST " + Math.min(Math.max(limit, 1), 100) + " ROWS ONLY");
        if (projectId != null) {
            qw.eq(AiAgentDraft::getProjectId, projectId);
        }
        if (StringUtils.hasText(status)) {
            qw.eq(AiAgentDraft::getStatus, status.trim().toUpperCase());
        }
        return draftMapper.selectList(qw).stream().map(this::toVO).toList();
    }

    public AiDraftVO get(String draftId) {
        expireStale();
        AiAgentDraft d = byDraftId(draftId);
        if (d == null) {
            throw new BizException(404, "草稿不存在：" + draftId);
        }
        return toVO(d);
    }

    /**
     * 确认执行（幂等）。
     *
     * <p>顺序很关键：**先抢占状态再执行**。若先执行再改状态，两次并发确认会各插一条数据；
     * 反过来，条件更新只有一方成功，另一方直接返回"已确认"。
     */
    public AiDraftVO confirm(String draftId, Long userId, Set<String> roles) {
        AiAgentDraft d = byDraftId(draftId);
        if (d == null) {
            throw new BizException(404, "草稿不存在：" + draftId);
        }
        if (AiAgentDraft.CONFIRMED.equals(d.getStatus())) {
            return toVO(d); // 幂等：重复确认直接返回既有结果
        }
        if (!AiAgentDraft.DRAFT.equals(d.getStatus())) {
            throw new BizException(409, "该草稿已是「" + d.getStatus() + "」状态，不能再确认");
        }
        AiCapabilityPolicy.WriteAction spec = capability.writeAction(d.getAction());
        if (spec == null) {
            throw new BizException(400, "动作未登记，禁止执行：" + d.getAction());
        }
        if (roles != null && !roles.isEmpty() && spec.requiredRoles().stream().noneMatch(roles::contains)) {
            throw new BizException(403, "当前角色无权执行该动作：" + d.getAction());
        }
        DraftActionHandler handler = actionRegistry.of(d.getAction()).orElseThrow(
                () -> new BizException(400, "该动作尚未实现执行器：" + d.getAction()));

        int claimed = draftMapper.update(null, new LambdaUpdateWrapper<AiAgentDraft>()
                .eq(AiAgentDraft::getDraftId, draftId)
                .eq(AiAgentDraft::getStatus, AiAgentDraft.DRAFT)
                .set(AiAgentDraft::getStatus, AiAgentDraft.CONFIRMED)
                .set(AiAgentDraft::getConfirmTime, LocalDateTime.now())
                .set(AiAgentDraft::getConfirmUser, userId == null ? null : String.valueOf(userId)));
        if (claimed == 0) {
            // 并发下另一个请求刚确认完：按幂等返回最新状态
            AiAgentDraft latest = byDraftId(draftId);
            if (latest != null && AiAgentDraft.CONFIRMED.equals(latest.getStatus())) {
                return toVO(latest);
            }
            throw new BizException(409, "草稿状态已变化，请刷新后重试");
        }

        Map<String, Object> payload = parseMap(d.getPayloadJson());
        Long resultId = handler.apply(d, payload, userId);
        d.setStatus(AiAgentDraft.CONFIRMED);
        d.setResultId(resultId);
        d.setConfirmTime(LocalDateTime.now());
        d.setConfirmUser(userId == null ? null : String.valueOf(userId));
        draftMapper.updateById(d);
        operationLogService.log("PROJECT", d.getProjectId(), "AI_DRAFT_CONFIRM",
                "确认 AI 草稿 " + d.getDraftId() + "（" + d.getAction() + "）→ 业务 id " + resultId);
        log.info("[ai-draft] 确认 draftId={} action={} resultId={} user={}",
                draftId, d.getAction(), resultId, userId);
        return toVO(d);
    }

    public AiDraftVO reject(String draftId, Long userId, String reason) {
        AiAgentDraft d = byDraftId(draftId);
        if (d == null) {
            throw new BizException(404, "草稿不存在：" + draftId);
        }
        if (AiAgentDraft.REJECTED.equals(d.getStatus())) {
            return toVO(d);
        }
        if (!AiAgentDraft.DRAFT.equals(d.getStatus())) {
            throw new BizException(409, "该草稿已是「" + d.getStatus() + "」状态，不能再拒绝");
        }
        d.setStatus(AiAgentDraft.REJECTED);
        d.setConfirmUser(userId == null ? null : String.valueOf(userId));
        d.setConfirmTime(LocalDateTime.now());
        d.setRemark(trim(reason, 480));
        draftMapper.updateById(d);
        operationLogService.log("PROJECT", d.getProjectId(), "AI_DRAFT_REJECT",
                "拒绝 AI 草稿 " + draftId + "（" + d.getAction() + "）" + (reason == null ? "" : "：" + reason));
        return toVO(d);
    }

    /**
     * 把超期未确认的草稿批量置为 EXPIRED。
     *
     * <p>放在 list 入口而不是依赖定时任务：草稿本来就是"有人打开才需要准"的东西，
     * 懒过期少一个调度组件、也不会因为服务停机而漏跑。**单条 SQL**，代价可忽略。
     */
    private void expireStale() {
        if (expireDays <= 0) {
            return;
        }
        try {
            int n = draftMapper.update(null, new LambdaUpdateWrapper<AiAgentDraft>()
                    .eq(AiAgentDraft::getStatus, AiAgentDraft.DRAFT)
                    .lt(AiAgentDraft::getCreateTime, LocalDateTime.now().minusDays(expireDays))
                    .set(AiAgentDraft::getStatus, AiAgentDraft.EXPIRED)
                    .set(AiAgentDraft::getRemark, "超期未确认，已自动失效"));
            if (n > 0) {
                log.info("[ai-draft] 已过期 {} 条超期草稿（阈值 {} 天）", n, expireDays);
            }
        } catch (Exception e) {
            // 过期失败不影响查询：宁可让人多看一条旧草稿，也不要列表打不开
            log.warn("[ai-draft] 过期处理失败（不影响读取）：{}", e.getMessage());
        }
    }

    // ── 内部 ────────────────────────────────────────────────────────────

    private AiAgentDraft byDraftId(String draftId) {
        if (!StringUtils.hasText(draftId)) {
            return null;
        }
        return draftMapper.selectOne(new LambdaQueryWrapper<AiAgentDraft>()
                .eq(AiAgentDraft::getDraftId, draftId.trim()));
    }

    /** 组装 VO：把 payload 与 before 拼成逐字段 diff。 */
    private AiDraftVO toVO(AiAgentDraft d) {
        AiDraftVO vo = new AiDraftVO();
        vo.setDraftId(d.getDraftId());
        vo.setAgentKey(d.getAgentKey());
        vo.setConversationId(d.getConversationId());
        vo.setProjectId(d.getProjectId());
        vo.setEntityType(d.getEntityType());
        vo.setAction(d.getAction());
        vo.setStatus(d.getStatus());
        vo.setCreateUser(d.getCreateUser());
        vo.setCreateTime(d.getCreateTime());
        vo.setConfirmTime(d.getConfirmTime());
        vo.setConfirmUser(d.getConfirmUser());
        vo.setResultId(d.getResultId());
        vo.setRemark(d.getRemark());
        vo.setEvidence(parseMap(d.getEvidenceJson()));

        Map<String, Object> payload = parseMap(d.getPayloadJson());
        Map<String, Object> before = actionRegistry.of(d.getAction())
                .map(h -> h.before(d, payload))
                .orElse(Map.of());
        List<AiDraftVO.Field> fields = new ArrayList<>();
        for (Map.Entry<String, Object> e : payload.entrySet()) {
            AiDraftVO.Field f = new AiDraftVO.Field();
            f.setKey(e.getKey());
            f.setLabel(DraftFieldLabels.of(e.getKey()));
            f.setBefore(before.get(e.getKey()) == null ? "" : String.valueOf(before.get(e.getKey())));
            f.setAfter(e.getValue() == null ? "" : String.valueOf(e.getValue()));
            fields.add(f);
        }
        vo.setFields(fields);
        return vo;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMap(String raw) {
        if (!StringUtils.hasText(raw)) {
            return Map.of();
        }
        try {
            Map<String, Object> m = json.readValue(raw, Map.class);
            return m == null ? Map.of() : new LinkedHashMap<>(m);
        } catch (Exception e) {
            log.warn("[ai-draft] JSON 解析失败（按空处理）：{}", e.getMessage());
            return Map.of();
        }
    }

    private static String trim(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }
}
