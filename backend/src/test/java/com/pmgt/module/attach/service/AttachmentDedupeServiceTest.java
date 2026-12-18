package com.pmgt.module.attach.service;

import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 查重（V25）：命中时回给调用方的是"已有附件"，不是错误。
 */
class AttachmentDedupeServiceTest {

    private final AttachmentMapper mapper = mock(AttachmentMapper.class);
    private final AttachmentDedupeService service = new AttachmentDedupeService(mapper);

    @Test
    void 同项目同指纹命中已有附件() {
        Attachment hit = new Attachment();
        hit.setId(88L);
        hit.setFileName("施工合同.pdf");
        hit.setBizType("PROJECT_PHASE");
        hit.setBizId(604L);
        hit.setUploadTime(LocalDateTime.of(2026, 9, 18, 10, 0));
        when(mapper.selectOne(any())).thenReturn(hit);

        Optional<AttachmentDedupeService.Hit> found = service.findInProject(67L, "abc123");
        assertTrue(found.isPresent());
        assertEquals(88L, found.get().attachmentId());
        assertEquals("施工合同.pdf", found.get().fileName());
    }

    @Test
    void 没有项目维度或指纹为空时不判重() {
        // 没有项目就无从界定"重复"（跨项目同文件是合法的），宁可不判
        assertTrue(service.findInProject(null, "abc").isEmpty());
        assertTrue(service.findInProject(1L, "  ").isEmpty());
        assertTrue(service.findInProject(1L, null).isEmpty());
    }

    @Test
    void 未命中返回空() {
        when(mapper.selectOne(any())).thenReturn(null);
        assertTrue(service.findInProject(1L, "nohit").isEmpty());
    }
}
