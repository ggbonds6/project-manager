package com.pmgt.module.ai.tool.tools;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.module.ai.tool.core.AiTool;
import com.pmgt.module.ai.tool.core.AiToolKind;
import com.pmgt.module.ai.tool.core.ToolContext;
import com.pmgt.module.ai.tool.core.ToolResult;
import com.pmgt.module.project.entity.Project;
import com.pmgt.module.project.mapper.ProjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读工具：按关键词/状态列项目。
 *
 * <p>为什么要有它：用户常常先问"有哪些项目""XX 项目"，模型得先定位到 id 才能调后续工具；
 * 只给一个 get_project 会让模型被迫瞎猜 id。
 */
@Component
public class ListProjectsTool implements AiTool {

    private static final int MAX_LIMIT = 50;
    private static final int DEFAULT_LIMIT = 20;

    private final ProjectMapper projectMapper;

    public ListProjectsTool(ProjectMapper projectMapper) {
        this.projectMapper = projectMapper;
    }

    @Override
    public String name() {
        return "list_projects";
    }

    @Override
    public String description() {
        return "按关键词（项目名/编码）或状态列出项目，返回 id、名称、状态、预算与计划工期。用于定位项目。";
    }

    @Override
    public AiToolKind kind() {
        return AiToolKind.READ;
    }

    @Override
    public String[] tables() {
        return new String[]{"project"};
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("keyword", Map.of("type", "string", "description", "项目名或编码的模糊关键词"));
        props.put("status", Map.of("type", "string", "description", "项目状态（字典值）"));
        props.put("limit", Map.of("type", "integer", "description", "最多返回几条，默认 20，上限 50"));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        return schema;
    }

    @Override
    public ToolResult execute(ToolContext ctx, Map<String, Object> args) {
        Object kwRaw = args.get("keyword");
        String keyword = kwRaw == null ? null : String.valueOf(kwRaw).trim();
        Object stRaw = args.get("status");
        String status = stRaw == null ? null : String.valueOf(stRaw).trim();
        Long limitArg = GetProjectTool.longArg(args, "limit");
        int limit = limitArg == null || limitArg <= 0 ? DEFAULT_LIMIT : (int) Math.min(limitArg, MAX_LIMIT);

        LambdaQueryWrapper<Project> qw = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            qw.and(w -> w.like(Project::getName, keyword).or().like(Project::getCode, keyword));
        }
        if (StringUtils.hasText(status)) {
            qw.eq(Project::getStatus, status);
        }
        qw.orderByDesc(Project::getId).last("FETCH FIRST " + limit + " ROWS ONLY");

        List<Map<String, Object>> list = new ArrayList<>();
        for (Project p : projectMapper.selectList(qw)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("projectId", p.getId());
            m.put("name", p.getName());
            m.put("code", p.getCode());
            m.put("status", p.getStatus());
            m.put("budgetAmount", p.getBudgetAmount());
            m.put("planStartDate", p.getPlanStartDate());
            m.put("planFinishDate", p.getPlanFinishDate());
            list.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("count", list.size());
        data.put("projects", list);
        return ToolResult.ok(data, list.isEmpty() ? "没有匹配的项目" : "匹配到 " + list.size() + " 个项目");
    }
}
