package com.pmgt.module.attach.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 后台上传任务（上传记录）视图对象。
 * 不含 temp_path 等内部路径，避免泄露服务端目录结构。
 */
@Data
public class AttachmentUploadTaskVO {

    private Long id;
    private Long projectId;
    private String bizType;
    private Long bizId;
    private String attachType;
    private String fileName;
    private Long fileSize;
    private String fileExt;
    /** 归属阶段名（bizType=PROJECT_PHASE 时填，便于前端展示「所属阶段」标签） */
    private String phaseName;
    /** 归属合同名（bizType=CONTRACT 时填，便于前端展示「所属合同」标签） */
    private String bizName;
    /** PENDING | UPLOADING | SUCCESS | FAILED */
    private String status;
    private Integer progress;
    private String errorMsg;
    /** 成功后关联的正式附件 id（前端据此刷新列表/预览） */
    private Long attachmentId;
    private Long uploadUserId;

    /**
     * 是否为"命中重复、复用已有附件"的结果（V25）。
     *
     * <p>为 true 时不会新建附件、也不会触发解析——前端应提示"该文件已存在，已复用"而不是轮询进度。
     */
    private Boolean reused;

    /** 复用时命中的已有附件 id（与 {@link #reused} 同时出现） */
    private Long reusedAttachmentId;

    /** 复用时命中的附件上传时间，用于提示"已于某时上传" */
    private String reusedUploadTime;
    private LocalDateTime createTime;
    private LocalDateTime finishTime;
}
