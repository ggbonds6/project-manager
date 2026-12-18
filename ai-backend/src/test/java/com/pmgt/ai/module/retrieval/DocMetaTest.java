package com.pmgt.ai.module.retrieval;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link DocMeta#fillMissing(DocMeta)} 的<b>"补空不覆盖"</b>语义（无状态化补漏，2026-11-05）。
 *
 * <p>为什么这是本轮最需要钉住的不变式：这七个字段的<b>知情人不同</b>——
 * {@code attachment_id}/{@code project_id}/{@code source}/{@code created_at} 由解析时自证，
 * {@code phase_code}/{@code doc_type}/{@code security_level} 只有主系统知道（{@code PUT /documents/{id}/meta}）。
 * 若重解析时整体覆盖，就会把主系统补录的权威值抹成空串，而 {@link SearchScope} 的纪律是
 * <b>"缺失即越界"</b>——于是这份文档从带作用域的问答里消失，不报错、日志里也看不出来。
 */
class DocMetaTest {

    private static DocMeta agentSide() {
        return new DocMeta("att-101", "proj-9", "", "", "", "upload-task", "2026-11-05T10:00:00Z");
    }

    private static DocMeta mainSystemSide() {
        return new DocMeta("", "", "PHASE-2", "INTERNAL", "CONTRACT", "", "");
    }

    @Test
    @DisplayName("补空：AI 自证四个字段 + 主系统补录三个字段，合并后七个都在")
    void fillsBlanksFromBothSides() {
        DocMeta merged = agentSide().fillMissing(mainSystemSide());
        assertEquals("att-101", merged.attachmentId());
        assertEquals("proj-9", merged.projectId());
        assertEquals("PHASE-2", merged.phaseCode());
        assertEquals("INTERNAL", merged.securityLevel());
        assertEquals("CONTRACT", merged.docType());
        assertEquals("upload-task", merged.source());
        assertEquals("2026-11-05T10:00:00Z", merged.createdAt());
    }

    @Test
    @DisplayName("补空不覆盖：已有值一律不动（重解析不得抹掉主系统补录的 authoritative 值）")
    void neverOverwritesExistingValues() {
        DocMeta existing = new DocMeta("att-101", "proj-9", "PHASE-1", "SECRET", "CONTRACT",
                "upload-task", "2026-11-01T00:00:00Z");
        DocMeta reparse = new DocMeta("att-101", "proj-9", "PHASE-9", "PUBLIC", "OTHER",
                "reparse", "2026-11-05T10:00:00Z");

        DocMeta merged = existing.fillMissing(reparse);

        assertEquals("PHASE-1", merged.phaseCode(), "阶段码以主系统补录为准");
        assertEquals("SECRET", merged.securityLevel(), "密级只降不升会变成越权，不能被重解析放宽");
        assertEquals("CONTRACT", merged.docType());
        assertEquals("upload-task", merged.source());
        assertEquals("2026-11-01T00:00:00Z", merged.createdAt());
    }

    @Test
    @DisplayName("顺序无关：先主系统后 AI 自证，结果与反序一致（幂等合并）")
    void mergeIsOrderIndependentForDisjointFields() {
        assertEquals(agentSide().fillMissing(mainSystemSide()), mainSystemSide().fillMissing(agentSide()));
    }

    @Test
    @DisplayName("null 补入是 no-op；空串补入不会把已有值清空")
    void nullOrBlankIncomingIsHarmless() {
        DocMeta existing = agentSide();
        assertEquals(existing, existing.fillMissing(null));
        assertEquals(existing, existing.fillMissing(DocMeta.EMPTY));
    }

    @Test
    @DisplayName("合并结果永不产生 null：缺就是空串（与 fromMap 同一口径，避免 NPE 与\"null\"字面量入库）")
    void mergeNeverProducesNull() {
        DocMeta merged = DocMeta.fromMap(Map.of()).fillMissing(new DocMeta(
                null, null, null, null, null, null, null));
        assertTrue(merged.isEmpty());
        merged.toMap().forEach((key, value) -> {
            assertEquals("", value, key + " 应为空串而不是 null");
        });
    }

    @Test
    @DisplayName("toMap → fromMap 往返一致；sparseMap 只带非空字段（缺什么就不写什么）")
    void mapRoundTripAndSparse() {
        DocMeta meta = agentSide().fillMissing(mainSystemSide());

        Map<String, Object> plain = meta.toMap();
        assertEquals(7, plain.size(), "toMap 恒有七个键（缺的写空串），供索引 mapping 对齐");
        assertEquals(meta, DocMeta.fromMap(plain));

        Map<String, Object> sparse = meta.sparseMap();
        assertEquals(7, sparse.size());
        assertFalse(sparse.containsKey("nope"));

        Map<String, Object> partial = new LinkedHashMap<>();
        partial.put("project_id", "proj-9");
        partial.put("phase_code", "  PHASE-2  ");
        DocMeta read = DocMeta.fromMap(partial);
        assertEquals("proj-9", read.projectId());
        assertEquals("PHASE-2", read.phaseCode(), "fromMap 会 strip，避免带空白的值在 keyword 字段里变成两个桶");
        assertEquals("", read.attachmentId());
        assertTrue(DocMeta.fromMap(null).isEmpty(), "null 映射按\"什么都不知道\"处理，不抛错");
    }
}
