package com.pmgt.module.ai.tool.core;

/** 工具调用被权限拒绝（表不在可读白名单 / 动作未登记 / 角色不足）。 */
public class ToolDeniedException extends RuntimeException {

    public ToolDeniedException(String message) {
        super(message);
    }
}
