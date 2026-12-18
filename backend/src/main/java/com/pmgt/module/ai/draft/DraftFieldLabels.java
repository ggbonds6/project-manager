package com.pmgt.module.ai.draft;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 草稿字段的中文标签（diff 展示用）。
 *
 * <p>为什么要集中一张表：diff 是给人看的，"paidAmount"这种键名没人看得懂；
 * 而模型输出的字段名必须是稳定的英文键（否则没法落库）。两者分离，翻译放这里。
 * 未收录的键原样显示，不吞信息。
 */
public final class DraftFieldLabels {

    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        LABELS.put("nodeCode", "付款节点");
        LABELS.put("nodeName", "节点名称");
        LABELS.put("conditionDesc", "付款条件");
        LABELS.put("planAmount", "计划金额(元)");
        LABELS.put("paidAmount", "实付金额(元)");
        LABELS.put("planDate", "计划付款日期");
        LABELS.put("paidDate", "实际付款日期");
        LABELS.put("status", "付款状态");
        LABELS.put("payMethod", "支付方式");
        LABELS.put("handler", "经办人");
        LABELS.put("invoiceNo", "发票号");
        LABELS.put("voucherNo", "凭证号");
        LABELS.put("payeeName", "收款户名");
        LABELS.put("payeeBank", "收款开户行");
        LABELS.put("payeeAccount", "收款账号");
        LABELS.put("remark", "备注");
        LABELS.put("contractId", "所属合同");
    }

    private DraftFieldLabels() {
    }

    public static String of(String key) {
        return LABELS.getOrDefault(key, key);
    }
}
