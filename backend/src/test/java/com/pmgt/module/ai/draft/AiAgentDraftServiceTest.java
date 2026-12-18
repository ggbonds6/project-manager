package com.pmgt.module.ai.draft;

import com.pmgt.common.exception.BizException;
import com.pmgt.module.ai.capability.DefaultAiCapabilityPolicy;
import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.ai.mapper.AiAgentDraftMapper;
import com.pmgt.module.log.service.OperationLogService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 草稿状态机：确认幂等、拒绝后不能再确认、未登记动作/角色不足都拒绝。
 */
class AiAgentDraftServiceTest {

    private AiAgentDraftMapper mapper;
    private AiAgentDraftService service;
    private AtomicReference<Long> appliedResult;

    /**
     * MyBatis-Plus 的 Lambda 条件依赖 TableInfo 缓存，纯单测（不起 Spring）默认没有。
     * 这里显式初始化一次，否则 LambdaUpdateWrapper 构造时会抛
     * "can not find lambda cache for this entity"。
     */
    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                AiAgentDraft.class);
    }

    @BeforeEach
    void setUp() {
        mapper = mock(AiAgentDraftMapper.class);
        appliedResult = new AtomicReference<>();
        DraftActionHandler handler = new DraftActionHandler() {
            @Override
            public String action() {
                return "payment.create";
            }

            @Override
            public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
                return Map.of();
            }

            @Override
            public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
                appliedResult.set(99L);
                return 99L;
            }
        };
        service = new AiAgentDraftService(mapper, new DraftActionRegistry(List.of(handler)),
                new DefaultAiCapabilityPolicy(), mock(OperationLogService.class));
    }

    @Test
    void 未登记的动作不能创建草稿() {
        BizException e = assertThrows(BizException.class, () -> service.create("pm", "c1", 1L,
                "project.delete", Map.of(), Map.of(), 1L, Set.of("ADMIN")));
        assertTrue(e.getMessage().contains("未登记"));
    }

    @Test
    void 角色不足不能创建草稿() {
        BizException e = assertThrows(BizException.class, () -> service.create("pm", "c1", 1L,
                "payment.create", Map.of("paidAmount", "100"), Map.of("attachmentId", 1),
                9L, Set.of("VENDOR")));
        assertTrue(e.getMessage().contains("角色"));
    }

    @Test
    void 确认草稿会执行动作并回写resultId() {
        AiAgentDraft d = draft("DRAFT");
        when(mapper.selectOne(any())).thenReturn(d);
        when(mapper.update(any(), any())).thenReturn(1);

        var vo = service.confirm("d-1", 1L, Set.of("ADMIN"));

        assertEquals(99L, appliedResult.get(), "动作必须被执行");
        assertEquals("CONFIRMED", vo.getStatus());
        assertEquals(99L, vo.getResultId());
    }

    @Test
    void 重复确认是幂等的_不会二次执行() {
        AiAgentDraft d = draft("CONFIRMED");
        when(mapper.selectOne(any())).thenReturn(d);

        var vo = service.confirm("d-1", 1L, Set.of("ADMIN"));

        assertEquals("CONFIRMED", vo.getStatus());
        assertEquals(null, appliedResult.get(), "已确认的草稿不应再执行一次");
        verify(mapper, never()).update(any(), any());
    }

    @Test
    void 已拒绝的草稿不能再确认() {
        AiAgentDraft d = draft("REJECTED");
        when(mapper.selectOne(any())).thenReturn(d);

        BizException e = assertThrows(BizException.class,
                () -> service.confirm("d-1", 1L, Set.of("ADMIN")));
        assertTrue(e.getMessage().contains("不能再确认"));
    }

    @Test
    void 拒绝草稿置为REJECTED并记录原因() {
        AiAgentDraft d = draft("DRAFT");
        when(mapper.selectOne(any())).thenReturn(d);

        var vo = service.reject("d-1", 1L, "金额与凭证不符");
        assertEquals("REJECTED", vo.getStatus());
        assertEquals("金额与凭证不符", vo.getRemark());
    }

    private AiAgentDraft draft(String status) {
        AiAgentDraft d = new AiAgentDraft();
        d.setDraftId("d-1");
        d.setAction("payment.create");
        d.setEntityType("payment");
        d.setProjectId(1L);
        d.setStatus(status);
        d.setPayloadJson("{\"paidAmount\":\"100\",\"paidDate\":\"2026-11-09\"}");
        d.setEvidenceJson("{\"attachmentId\":1351,\"pageNo\":2}");
        return d;
    }
}
