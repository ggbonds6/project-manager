package com.pmgt.module.attach.service;

import com.pmgt.common.storage.AttachmentStorage;
import com.pmgt.module.ai.mapper.AttachmentAiTaskMapper;
import com.pmgt.module.ai.service.AiDocumentService;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import com.pmgt.module.attach.mapper.AttachmentUploadTaskMapper;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.mapper.PaymentMapper;
import com.pmgt.module.project.mapper.ProjectPhaseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 附件「全链路清理」的护栏（2026-11-06 重写；原 {@code AttachmentDeleteCascadeTest} 测的是
 * 控制器里那套内联编排，逻辑搬到 {@link AttachmentPurgeService} 后跟着搬过来）。
 *
 * <p>钉住五条红线：
 * <ol>
 *   <li><b>四层动作都会执行</b>：AI 索引/向量、对象存储、解析历史+上传记录、附件行——漏一层就是残留；</li>
 *   <li>存储删除失败 / AI 级联失败都<b>不阻断</b>（行仍要删，否则用户重试永远 404 或看到幽灵附件）；</li>
 *   <li>没有 {@code ai_doc_id}（未解析过）时<b>不调</b> AI（避免无效跨服务调用）；</li>
 *   <li>附件不存在时<b>不抛异常</b>（删项目时会遍历到已被删的附件，不能把项目删除搞失败）；</li>
 *   <li>清理结果要能如实汇报（{@code clean()} 与 warnings），否则"删了没删干净"没人知道。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class AttachmentPurgeServiceTest {

    @Mock AttachmentMapper attachmentMapper;
    @Mock AttachmentUploadTaskMapper uploadTaskMapper;
    @Mock AttachmentAiTaskMapper aiTaskMapper;
    @Mock AttachmentStorage attachmentStorage;
    @Mock AiDocumentService aiDocumentService;
    @Mock OperationLogService operationLogService;
    @Mock ProjectPhaseMapper phaseMapper;
    @Mock PaymentMapper paymentMapper;
    @Mock com.pmgt.module.project.mapper.ContractExtractSuggestionMapper suggestionMapper;

    private AttachmentPurgeService service;

    @BeforeEach
    void setUp() {
        service = new AttachmentPurgeService(attachmentMapper, uploadTaskMapper, aiTaskMapper,
                attachmentStorage, aiDocumentService, operationLogService, phaseMapper, paymentMapper, suggestionMapper);
    }

    private Attachment att(Long id, String aiDocId) {
        Attachment a = new Attachment();
        a.setId(id);
        a.setProjectId(66L);
        a.setFileName("施工合同.pdf");
        a.setBizType("PROJECT");
        a.setBizId(66L);
        a.setFilePath("2026/11/uuid-合同.pdf");
        a.setAiDocId(aiDocId);
        return a;
    }

    @Test
    void 四层都会执行_AI_存储_历史_附件行() {
        when(attachmentMapper.selectById(1L)).thenReturn(att(1L, "8c1d327988c34e7c"));
        when(attachmentStorage.delete("2026/11/uuid-合同.pdf")).thenReturn(true);
        when(attachmentMapper.deleteById(1L)).thenReturn(1);
        when(aiTaskMapper.delete(any())).thenReturn(2);
        when(uploadTaskMapper.delete(any())).thenReturn(1);
        when(suggestionMapper.delete(any())).thenReturn(1);

        AttachmentPurgeService.PurgeResult r = service.purge(1L, "手动删除");

        verify(aiDocumentService).delete("8c1d327988c34e7c");
        verify(attachmentStorage).delete("2026/11/uuid-合同.pdf");
        verify(aiTaskMapper).delete(any());
        verify(uploadTaskMapper).delete(any());
        // 合同抽取建议（V22）也引用了这份附件，必须一起清：否则删完还留一条"点开无来源"的待办
        verify(suggestionMapper).delete(any());
        verify(attachmentMapper).deleteById(1L);
        assertTrue(r.clean(), "四层都成功时 clean() 必须为 true");
        assertEquals(2, r.aiTasksRemoved);
        assertEquals(1, r.uploadTasksRemoved);
        assertTrue(r.warnings.isEmpty(), "不该有警告：" + r.warnings);
    }

    @Test
    void 存储删除失败不阻断_AI与附件行照常清理() {
        when(attachmentMapper.selectById(1L)).thenReturn(att(1L, "8c1d327988c34e7c"));
        when(attachmentMapper.deleteById(1L)).thenReturn(1);
        doThrow(new RuntimeException("OBS 网络超时")).when(attachmentStorage).delete(anyString());

        AttachmentPurgeService.PurgeResult r = service.purge(1L, "手动删除");

        verify(aiDocumentService).delete("8c1d327988c34e7c");
        verify(attachmentMapper).deleteById(1L);
        assertFalse(r.clean(), "存储没删掉就不算干净");
        assertTrue(r.warnings.stream().anyMatch(w -> w.contains("存储对象删除失败")), r.warnings.toString());
    }

    @Test
    void AI级联失败不阻断_存储与附件行照常清理() {
        when(attachmentMapper.selectById(1L)).thenReturn(att(1L, "8c1d327988c34e7c"));
        when(attachmentMapper.deleteById(1L)).thenReturn(1);
        doThrow(new RuntimeException("AI 服务不可达")).when(aiDocumentService).delete("8c1d327988c34e7c");

        AttachmentPurgeService.PurgeResult r = service.purge(1L, "手动删除");

        verify(attachmentStorage).delete("2026/11/uuid-合同.pdf");
        verify(attachmentMapper).deleteById(1L);
        assertFalse(r.clean());
        assertTrue(r.warnings.stream().anyMatch(w -> w.contains("AI 文档清理失败")), r.warnings.toString());
    }

    @Test
    void 未解析过的附件_不触发AI调用() {
        when(attachmentMapper.selectById(2L)).thenReturn(att(2L, null));
        when(attachmentMapper.deleteById(2L)).thenReturn(1);

        AttachmentPurgeService.PurgeResult r = service.purge(2L, "手动删除");

        verify(aiDocumentService, never()).delete(anyString());
        assertTrue(r.aiCleaned, "本来就没有 AI 产物，应视为已清");
    }

    @Test
    void 附件不存在时不抛异常_只记警告() {
        when(attachmentMapper.selectById(99L)).thenReturn(null);

        AttachmentPurgeService.PurgeResult r = service.purge(99L, "删除项目");

        verify(attachmentStorage, never()).delete(anyString());
        verify(aiDocumentService, never()).delete(anyString());
        assertFalse(r.warnings.isEmpty());
    }

    @Test
    void 按项目批量清理_会遍历每个附件并清残留任务() {
        Attachment a1 = att(11L, "doc-a");
        Attachment a2 = att(12L, null);
        when(attachmentMapper.selectList(any())).thenReturn(List.of(a1, a2));
        when(attachmentMapper.selectById(11L)).thenReturn(a1);
        when(attachmentMapper.selectById(12L)).thenReturn(a2);

        List<AttachmentPurgeService.PurgeResult> results =
                service.purgeByProjectIds(List.of(66L, 67L), "删除项目");

        assertEquals(2, results.size());
        verify(attachmentMapper).deleteById(11L);
        verify(attachmentMapper).deleteById(12L);
        // 残留任务：每个附件各清一次，末尾再按 project_id 兜底清一遍（共 3 次），
        // 所以这里只能断言"至少调用过"——次数不是契约，清掉才是。
        verify(aiTaskMapper, org.mockito.Mockito.atLeastOnce()).delete(any());
        verify(uploadTaskMapper, org.mockito.Mockito.atLeastOnce()).delete(any());
        assertTrue(service.summarize(results).contains("附件=2"));
    }

    @Test
    void 合同附件的项目归属取自冗余列_避免日志落空() {
        Attachment a = att(13L, null);
        a.setBizType("CONTRACT");
        a.setBizId(105L);
        a.setProjectId(67L);

        assertEquals(67L, service.projectIdOf(a));
    }

    @Test
    void 解析历史与上传任务的清理失败_不影响附件行删除() {
        when(attachmentMapper.selectById(1L)).thenReturn(att(1L, null));
        when(attachmentMapper.deleteById(1L)).thenReturn(1);
        when(aiTaskMapper.delete(any())).thenThrow(new RuntimeException("表锁"));
        when(uploadTaskMapper.delete(any())).thenThrow(new RuntimeException("表锁"));

        AttachmentPurgeService.PurgeResult r = service.purge(1L, "手动删除");

        verify(attachmentMapper).deleteById(1L);
        assertTrue(r.rowDeleted);
        assertEquals(2, r.warnings.size(), r.warnings.toString());
    }
}
