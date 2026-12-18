package com.pmgt.module.ai.tool.tools;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.module.ai.tool.core.AiTool;
import com.pmgt.module.ai.tool.core.AiToolKind;
import com.pmgt.module.ai.tool.core.ToolContext;
import com.pmgt.module.ai.tool.core.ToolResult;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读工具：列附件（含解析状态），用来回答"这个项目有哪些材料""解析好了没"。
 *
 * <p>**不返回**文件内容/对象键：内容要走 {@code read_doc_pages}，否则一次列表就把上下文塞满。
 */
@Component
public class ListAttachmentsTool implements AiTool {

    private static final int MAX_LIMIT = 50;
    private static final int DEFAULT_LIMIT = 20;

    private final AttachmentMapper attachmentMapper;

    public ListAttachmentsTool(AttachmentMapper attachmentMapper) {
        this.attachmentMapper = attachmentMapper;
    }

    @Override
    public String name() {
        return "list_attachments";
    }

    @Override
    public String description() {
        return "列出项目的附件（文件名/归属/大小/解析状态）。用于确认某份材料是否存在、是否已可检索。";
    }

    @Override
    public AiToolKind kind() {
        return AiToolKind.READ;
    }

    @Override
    public String[] tables() {
        return new String[]{"attachment"};
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", Map.of("type", "integer", "description", "项目 id；缺省用当前项目"));
        props.put("onlyReady", Map.of("type", "boolean", "description", "只看已可检索（READY）的附件"));
        props.put("limit", Map.of("type", "integer", "description", "最多返回几条，默认 20，上限 50"));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        return schema;
    }

    @Override
    public ToolResult execute(ToolContext ctx, Map<String, Object> args) {
        Long projectId = GetProjectTool.longArg(args, "projectId");
        if (projectId == null) {
            projectId = ctx == null ? null : ctx.projectId();
        }
        if (projectId == null) {
            return ToolResult.fail("BAD_ARGS", "缺少 projectId，且当前对话没有指定项目");
        }
        boolean onlyReady = Boolean.parseBoolean(String.valueOf(args.getOrDefault("onlyReady", "false")));
        int limit = clamp(GetProjectTool.longArg(args, "limit"));

        LambdaQueryWrapper<Attachment> qw = new LambdaQueryWrapper<Attachment>()
                .eq(Attachment::getProjectId, projectId)
                .orderByDesc(Attachment::getId)
                .last("FETCH FIRST " + limit + " ROWS ONLY");
        if (onlyReady) {
            qw.eq(Attachment::getAiIndexStatus, "READY");
        }
        List<Attachment> rows = attachmentMapper.selectList(qw);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Attachment a : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("attachmentId", a.getId());
            m.put("fileName", a.getFileName());
            m.put("bizType", a.getBizType());
            m.put("bizId", a.getBizId());
            m.put("sizeBytes", a.getFileSize());
            m.put("aiIndexStatus", a.getAiIndexStatus());
            m.put("uploadTime", a.getUploadTime());
            list.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectId", projectId);
        data.put("count", list.size());
        data.put("attachments", list);
        if (list.isEmpty()) {
            return ToolResult.ok(data, onlyReady ? "该项目没有已可检索的附件" : "该项目没有附件");
        }
        return ToolResult.ok(data, "该项目返回 " + list.size() + " 份附件（最多 " + limit + " 条）");
    }

    private static int clamp(Long raw) {
        if (raw == null || raw <= 0) {
            return DEFAULT_LIMIT;
        }
        return (int) Math.min(raw, MAX_LIMIT);
    }
}
