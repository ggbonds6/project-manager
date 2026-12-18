package com.pmgt.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 回写 {@code attachment} 的 AI 索引列（{@code ai_index_status} / {@code ai_doc_id} / {@code ai_indexed_at}）。
 *
 * <h2>为什么把它从 {@code AiTaskService} 里抽出来</h2>
 * <p>同一件事现在有<b>两个</b>写入者：既有的对账路径（{@code AiTaskService.applyRemote}）
 * 与新的流水线终态回调（{@code AiPipelineReportService.finish}）。
 * 如果第二处自己再写一遍 SQL，两份口径迟早会漂移——例如某一边忘了把
 * {@code ai_doc_id} 置回 NULL，附件页就会显示"已可检索"但点进去没有文档。
 * 抽成一个类 = 一份实现、两处调用，行为由构造保证一致。
 *
 * <p>本类是<b>纯搬运</b>：逻辑与抽取前逐行一致（含"用 wrapper 显式置 NULL"那条注释里的坑）。
 */
@Component
public class AiAttachmentIndexWriter {

    private static final Logger LOG = LoggerFactory.getLogger(AiAttachmentIndexWriter.class);

    private final AttachmentMapper attachmentMapper;

    /**
     * 合同要素抽取（V22）。**setter 注入 + 可空**：本类在大量单测里直接 new，
     * 加构造参数会把那些测试全改一遍；而不注入时的行为就是"不触发抽取"，与改造前一致。
     */
    private com.pmgt.module.project.service.ContractExtractService contractExtractService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setContractExtractService(
            com.pmgt.module.project.service.ContractExtractService contractExtractService) {
        this.contractExtractService = contractExtractService;
    }

    public AiAttachmentIndexWriter(AttachmentMapper attachmentMapper) {
        this.attachmentMapper = attachmentMapper;
    }

    /**
     * 写附件索引状态。
     *
     * @param attachmentId 附件 id（null 直接忽略——任务行可能没有附件，历史数据里出现过）
     * @param status       {@link AiScopeResolver} 的四个状态之一
     * @param docId        AI 文档 id；null 表示要「清空」这一列
     * @param indexedAt    入库时刻；null 表示要「清空」这一列
     */
    public void write(Long attachmentId, String status, String docId, LocalDateTime indexedAt) {
        if (attachmentId == null) {
            return;
        }
        Attachment update = new Attachment();
        update.setId(attachmentId);
        update.setAiIndexStatus(status);
        update.setAiDocId(docId);
        update.setAiIndexedAt(indexedAt);
        // updateById 忽略 null：doc_id / indexed_at 需要能"清空"，
        // 所以当它们为 null 时用 wrapper 显式置 NULL
        attachmentMapper.updateById(update);
        if (docId == null) {
            attachmentMapper.update(null,
                    new LambdaUpdateWrapper<Attachment>()
                            .eq(Attachment::getId, attachmentId)
                            .set(Attachment::getAiDocId, null));
        }
        if (indexedAt == null) {
            attachmentMapper.update(null,
                    new LambdaUpdateWrapper<Attachment>()
                            .eq(Attachment::getId, attachmentId)
                            .set(Attachment::getAiIndexedAt, null));
        }
        // 解析成功（READY + docId）是"可以做合同抽取"的唯一信号。
        // 必须挂在这里而不是 finish 回调：READY 有两个写入者（finish 与对账
        // AiTaskService.applyRemote），只挂 finish 会漏掉"AI 服务先完成、主系统靠对账才发现"
        // 这一大类（真机首跑就是这样：状态已 READY，抽取却从没触发）。
        // 抽取本身异步且幂等（已存在 PENDING 建议则跳过），重复调用无副作用。
        if (AiScopeResolver.STATUS_READY.equals(status) && docId != null && !docId.isBlank()) {
            if (contractExtractService == null) {
                LOG.warn("[attach-index] 附件 {} 已 READY，但合同抽取服务未注入（setter 未生效），跳过", attachmentId);
            } else {
                LOG.info("[attach-index] 附件 {} 已 READY，提交合同抽取检查（docId={}）", attachmentId, docId);
                contractExtractService.triggerAfterParsed(attachmentId, docId);
            }
        }
    }
}
