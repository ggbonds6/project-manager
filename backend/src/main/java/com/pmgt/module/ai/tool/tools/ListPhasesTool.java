package com.pmgt.module.ai.tool.tools;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.module.ai.tool.core.AiTool;
import com.pmgt.module.ai.tool.core.AiToolKind;
import com.pmgt.module.ai.tool.core.ToolContext;
import com.pmgt.module.ai.tool.core.ToolResult;
import com.pmgt.module.project.entity.ProjectPhase;
import com.pmgt.module.project.mapper.ProjectPhaseMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读工具：项目阶段（流程进展）。
 *
 * <p>返回计划/实际起止与状态：审查看"卡在哪一步""逾期多久"，全靠这几列。
 */
@Component
public class ListPhasesTool implements AiTool {

    private final ProjectPhaseMapper phaseMapper;

    public ListPhasesTool(ProjectPhaseMapper phaseMapper) {
        this.phaseMapper = phaseMapper;
    }

    @Override
    public String name() {
        return "list_phases";
    }

    @Override
    public String description() {
        return "列出项目各阶段（名称/状态/计划与实际起止/负责人）。用于回答流程进展、卡点与逾期。";
    }

    @Override
    public AiToolKind kind() {
        return AiToolKind.READ;
    }

    @Override
    public String[] tables() {
        return new String[]{"project_phase"};
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", Map.of("type", "integer", "description", "项目 id；缺省用当前项目"));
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
        List<ProjectPhase> rows = phaseMapper.selectList(new LambdaQueryWrapper<ProjectPhase>()
                .eq(ProjectPhase::getProjectId, projectId)
                .orderByAsc(ProjectPhase::getId));
        List<Map<String, Object>> list = new ArrayList<>();
        for (ProjectPhase p : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("phaseId", p.getId());
            m.put("phaseName", p.getPhaseName());
            m.put("status", p.getStatus());
            m.put("planStartDate", p.getPlanStartDate());
            m.put("planFinishDate", p.getPlanFinishDate());
            m.put("actualStartDate", p.getActualStartDate());
            m.put("actualFinishDate", p.getActualFinishDate());
            m.put("managerUserId", p.getManagerUserId());
            m.put("note", p.getNote());
            m.put("percent", p.getPercent());
            list.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectId", projectId);
        data.put("count", list.size());
        data.put("phases", list);
        return ToolResult.ok(data, list.isEmpty() ? "该项目没有阶段" : "共 " + list.size() + " 个阶段");
    }
}
