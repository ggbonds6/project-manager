package com.pmgt.module.ai.query;

import com.pmgt.common.api.R;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * L4 受限 NL2SQL 的 RPC 入口（2026-11-04 新增；与 {@link AiQueryController} 同一鉴权链）。
 *
 * <pre>
 * POST /api/ai/query/sql
 * Header: Authorization: Bearer &lt;scope_token&gt;
 * Body:   {"sql": "select status, count(*) c from project where project_id in (66) group by status"}
 * 200:    {"code":0,"data":{"rows":[...],"columns":[...],"rowCount":1,"truncated":false,"caliber":"…","data_time":"…"}}
 * </pre>
 *
 * <p>安全边界全部在 {@link AiSqlQueryService#guard} 里（只读、单语句、表白名单、必须带范围内
 * project_id、行数上限、超时、审计）——控制器只做转发。
 */
@RestController
@RequestMapping("/api/ai/query")
public class AiSqlQueryController {

    private final AiSqlQueryService sqlQueryService;

    public AiSqlQueryController(AiSqlQueryService sqlQueryService) {
        this.sqlQueryService = sqlQueryService;
    }

    @PostMapping("/sql")
    public R<Map<String, Object>> query(@RequestBody(required = false) Map<String, Object> body) {
        String sql = body == null || body.get("sql") == null ? null : String.valueOf(body.get("sql"));
        return R.ok(sqlQueryService.query(sql));
    }
}
