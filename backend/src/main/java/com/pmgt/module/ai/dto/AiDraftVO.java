package com.pmgt.module.ai.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 草稿视图（前端 Diff 卡片直接吃这个结构）。
 *
 * <p>前端不需要自己解析 payloadJson：服务端把每个字段算成 `{key,label,before,after}`，
 * 前端只负责渲染"新增/修改"两种样式。
 */
@Data
public class AiDraftVO {

    private String draftId;
    private String agentKey;
    private String conversationId;
    private Long projectId;
    private String entityType;
    private String action;
    /** DRAFT | CONFIRMED | REJECTED | EXPIRED */
    private String status;
    private String createUser;
    private LocalDateTime createTime;
    private LocalDateTime confirmTime;
    private String confirmUser;
    private Long resultId;
    private String remark;

    /** 依据（附件 + 页码 + 片段），前端展示"凭什么这么改" */
    private Map<String, Object> evidence;

    /** 逐字段 diff */
    private List<Field> fields = new ArrayList<>();

    @Data
    public static class Field {
        private String key;
        private String label;
        /** 变更前（新增类为空串，而不是 null，前端好渲染） */
        private String before;
        private String after;
    }
}
