package com.pmgt.module.ai.draft;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * 草稿 payload 取值工具。
 *
 * <p>模型给的 JSON 类型不稳定（数字可能是字符串、金额可能带千分位与"元"、日期可能带时间），
 * 每个 handler 各写一遍解析只会让容错口径不一致——集中在这里，改一处全生效。
 * <b>解析失败一律返回 null（不猜值）</b>：让用户在 Diff 里看到"空"，比塞一个错误值安全。
 */
final class DraftPayload {

    private DraftPayload() {
    }

    static String text(Map<String, Object> payload, String key) {
        Object v = payload.get(key);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    static Long longOf(Map<String, Object> payload, String key) {
        String s = text(payload, key);
        if (s == null) {
            return null;
        }
        try {
            return Long.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static BigDecimal decimalOf(Map<String, Object> payload, String key) {
        String s = text(payload, key);
        if (s == null) {
            return null;
        }
        try {
            return new BigDecimal(s.replace(",", "").replace("￥", "").replace("元", "").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static Integer intOf(Map<String, Object> payload, String key) {
        String s = text(payload, key);
        if (s == null) {
            return null;
        }
        try {
            return Integer.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static LocalDate dateOf(Map<String, Object> payload, String key) {
        String s = text(payload, key);
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (Exception e) {
            return null;
        }
    }

    /** 用于 before 快照：null → 空串，便于前端直接渲染 diff。 */
    static String asText(Object v) {
        return v == null ? "" : String.valueOf(v);
    }
}
