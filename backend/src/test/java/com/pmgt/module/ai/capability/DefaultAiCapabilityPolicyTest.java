package com.pmgt.module.ai.capability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 能力边界（V24）的护栏——这几条一旦松动，等于把"AI 能看到/改动什么"交给运气。
 */
class DefaultAiCapabilityPolicyTest {

    private final DefaultAiCapabilityPolicy policy = new DefaultAiCapabilityPolicy();

    @Test
    void 未登记的表一律不可读_用户表永远不在白名单() {
        assertFalse(policy.canReadTable("sys_user"), "用户表绝不能进可读清单");
        assertFalse(policy.canReadTable("whatever_new_table"));
        assertFalse(policy.canReadTable(null));
        assertTrue(policy.canReadTable("payment"));
        assertTrue(policy.canReadTable("PROJECT"), "大小写不敏感（模型可能给大写）");
    }

    @Test
    void 未登记的写动作一律拒绝() {
        assertNull(policy.writeAction("project.delete"), "没登记的动作必须拒绝");
        assertNull(policy.writeAction(""));
        AiCapabilityPolicy.WriteAction create = policy.writeAction("payment.create");
        assertNotNull(create);
        assertEquals("payment", create.entityType());
        assertTrue(create.requiresConfirm(), "写付款必须人工确认");
        assertTrue(create.requiredRoles().contains("ADMIN"));
    }

    @Test
    void 账号类敏感列脱敏后保留后四位() {
        assertTrue(policy.isSensitive("payment", "payee_account"));
        assertEquals("****6789", policy.mask("payment", "payee_account", "6222021234566789"));
        assertEquals("****", policy.mask("payment", "payee_account", "12"), "短账号也不泄露原文");
    }

    @Test
    void 非敏感列原样返回_null安全() {
        assertFalse(policy.isSensitive("payment", "invoice_no"));
        assertEquals("INV-001", policy.mask("payment", "invoice_no", "INV-001"));
        assertNull(policy.mask("payment", "payee_account", null));
    }
}
