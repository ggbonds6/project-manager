package com.pmgt.module.attach.controller;

import com.pmgt.common.api.R;
import com.pmgt.common.storage.AttachmentStorage;
import com.pmgt.module.ai.service.AiDocumentService;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import com.pmgt.module.attach.mapper.AttachmentUploadTaskMapper;
import com.pmgt.module.attach.service.AttachmentAvailabilityService;
import com.pmgt.module.attach.service.AttachmentUploadService;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.mapper.ContractMapper;
import com.pmgt.module.project.mapper.PaymentMapper;
import com.pmgt.module.project.mapper.ProjectMapper;
import com.pmgt.module.project.mapper.ProjectPhaseMapper;
import com.pmgt.module.project.service.ContractLinkService;
import com.pmgt.module.project.service.ProjectScopeService;
import com.pmgt.module.system.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 附件删除的三层级联编排（code-1.26/1.27）：
 * 元数据伪删除 → 物理文件删除（best-effort）→ AI 产物级联清理（best-effort）。
 *
 * <p>钉住三条红线：
 * <ol>
 *   <li>三层动作在删除路径上<b>都会被调用</b>（漏掉任何一层就是数据残留）；</li>
 *   <li>物理文件删除失败 / AI 级联失败都<b>不阻断</b>删除（行已伪删除，重试 404 的体验更差）；</li>
 *   <li>没有 ai_doc_id（未解析过）的附件<b>不触发</b> AI 级联（避免对 AI 服务的无效调用）。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class AttachmentDeleteCascadeTest {

    @Mock AttachmentMapper attachmentMapper;
    @Mock ProjectMapper projectMapper;
    @Mock ProjectPhaseMapper phaseMapper;
    @Mock PaymentMapper paymentMapper;
    @Mock ContractMapper contractMapper;
    @Mock ContractLinkService contractLinkService;
    @Mock SysUserMapper userMapper;
    @Mock OperationLogService operationLogService;
    @Mock AttachmentStorage attachmentStorage;
    @Mock AttachmentUploadService uploadService;
    @Mock AttachmentUploadTaskMapper taskMapper;
    @Mock AttachmentAvailabilityService availabilityService;
    @Mock ProjectScopeService attachmentScope;
    @Mock AiDocumentService aiDocumentService;

    private AttachmentController controller;

    @BeforeEach
    void setUp() {
        controller = new AttachmentController(attachmentMapper, projectMapper, phaseMapper, paymentMapper,
                contractMapper, contractLinkService, userMapper, operationLogService,
                attachmentStorage, uploadService, taskMapper, availabilityService, aiDocumentService,
                attachmentScope);
    }

    private Attachment att(Long id, String aiDocId) {
        Attachment a = new Attachment();
        a.setId(id);
        a.setFileName("施工合同.pdf");
        a.setBizType("PROJECT");
        a.setBizId(66L);
        a.setFilePath("2026/11/uuid-合同.pdf");
        a.setAiDocId(aiDocId);
        return a;
    }

    private R<Void> delete(Long id) {
        return controller.delete(id);
    }

    @Test
    void 三层级联都会执行_伪删除_物理文件_AI级联() {
        when(attachmentMapper.selectById(1L)).thenReturn(att(1L, "8c1d327988c34e7c"));
        when(attachmentStorage.delete("2026/11/uuid-合同.pdf")).thenReturn(true);
        when(attachmentMapper.deleteById(1L)).thenReturn(1);

        R<Void> r = delete(1L);

        assertEquals(0, r.getCode());
        verify(attachmentMapper).deleteById(1L);
        verify(attachmentStorage).delete("2026/11/uuid-合同.pdf");
        verify(aiDocumentService).delete("8c1d327988c34e7c");
    }

    @Test
    void 物理文件删除失败不阻断_且AI级联仍然执行() {
        when(attachmentMapper.selectById(1L)).thenReturn(att(1L, "8c1d327988c34e7c"));
        when(attachmentMapper.deleteById(1L)).thenReturn(1);
        doThrow(new RuntimeException("OBS 网络超时")).when(attachmentStorage).delete(anyString());

        R<Void> r = assertDoesNotThrow(() -> delete(1L));

        assertEquals(0, r.getCode());
        verify(aiDocumentService).delete("8c1d327988c34e7c");
    }

    @Test
    void AI级联失败不阻断_删除仍成功返回() {
        when(attachmentMapper.selectById(1L)).thenReturn(att(1L, "8c1d327988c34e7c"));
        when(attachmentMapper.deleteById(1L)).thenReturn(1);
        doThrow(new RuntimeException("AI 服务不可达")).when(aiDocumentService).delete("8c1d327988c34e7c");

        R<Void> r = assertDoesNotThrow(() -> delete(1L));

        assertEquals(0, r.getCode());
        verify(attachmentStorage).delete("2026/11/uuid-合同.pdf");
    }

    @Test
    void 未解析过的附件_不触发AI级联() {
        when(attachmentMapper.selectById(2L)).thenReturn(att(2L, null));
        when(attachmentMapper.deleteById(2L)).thenReturn(1);

        R<Void> r = delete(2L);

        assertEquals(0, r.getCode());
        verify(aiDocumentService, never()).delete(anyString());
        verify(aiDocumentService, never()).delete(eq((String) null));
    }

    @Test
    void 附件不存在返回404且不触碰存储与AI() {
        when(attachmentMapper.selectById(99L)).thenReturn(null);

        // 纯单元测试没有 GlobalExceptionHandler：BizException 直接向上抛（线上由它转 404 响应）
        com.pmgt.common.exception.BizException e = org.junit.jupiter.api.Assertions.assertThrows(
                com.pmgt.common.exception.BizException.class, () -> delete(99L));

        assertEquals(404, e.getCode());
        verify(attachmentStorage, never()).delete(anyString());
        verify(aiDocumentService, never()).delete(anyString());
    }

    /** AI 侧级联响应里带 index_warning（OS 清理失败）时主系统不应感知为错误——孤儿清理有兜底。 */
    @Test
    void 物理文件本来就缺失_返回false但流程照常() {
        when(attachmentMapper.selectById(3L)).thenReturn(att(3L, "ba2ec23952dc443c"));
        when(attachmentMapper.deleteById(3L)).thenReturn(1);
        when(attachmentStorage.delete("2026/11/uuid-合同.pdf")).thenReturn(false);

        R<Void> r = assertDoesNotThrow(() -> delete(3L));

        assertEquals(0, r.getCode());
        verify(aiDocumentService).delete("ba2ec23952dc443c");
    }
}
