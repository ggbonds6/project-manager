package com.pmgt.module.ai.query;

import com.pmgt.module.log.service.OperationLogService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * L4 受限 NL2SQL（2026-11-04 新增）——AI 生成 SELECT，主系统校验后执行。
 *
 * <h2>安全边界（缺一不可）</h2>
 * <ol>
 *   <li><b>只读连接</b>：{@code Connection.setReadOnly(true)} + 只执行 {@code SELECT}；</li>
 *   <li><b>单语句</b>：不允许分号分隔的多语句、不允许注释（{@code --}、{@code /*}）；</li>
 *   <li><b>表白名单</b>：只允许 project / contract / payment / project_phase / project_division / attachment；</li>
 *   <li><b>必须带 project_id 条件</b>：且字面量必须落在本次授权的项目范围内（防止全表扫描与越权）；</li>
 *   <li><b>行数上限</b>：无 LIMIT/FETCH 时自动包一层 {@code ROWNUM <= 200}；有也由 {@code Statement.setMaxRows} 兜底；</li>
 *   <li><b>超时</b>：5 秒；<b>全量审计</b>：SQL 摘要 + 行数 + 耗时写操作日志。</li>
 * </ol>
 *
 * <p>为什么由主系统执行而不是 AI 直连库：AI 只负责"写候选 SQL"，校验与执行留在有审计、
 * 有连接凭据、有事务控制的一侧——这与 §11「AI 不直连库」的纪律一致，放开的是"表达力"而不是"权限"。
 */
@Slf4j
@Service
public class AiSqlQueryService {

    /** 允许查询的表（均为业务表；不含用户/权限/字典等敏感表）。 */
    private static final Set<String> ALLOWED_TABLES = Set.of(
            "project", "contract", "payment", "project_phase", "project_division", "attachment");

    /** 禁止出现的关键字（即使以字符串形式绕过 SELECT 前缀也挡一层）。 */
    private static final Set<String> FORBIDDEN_WORDS = Set.of(
            "insert", "update", "delete", "drop", "alter", "create", "truncate", "grant", "revoke",
            "merge", "commit", "rollback", "savepoint", "execute", "call", "rename", "lock");

    private static final Set<String> SYSTEM_SCHEMAS = Set.of(
            "sys", "system", "dual", "information_schema", "pg_catalog", "mysql", "performance_schema");

    private static final int MAX_ROWS = 200;
    private static final int TIMEOUT_SECONDS = 5;
    private static final int SQL_DIGEST_CHARS = 200;

    private static final Pattern TABLE_REF = Pattern.compile(
            "(?i)\\b(?:from|join)\\s+([a-z_][a-z0-9_]*)");
    private static final Pattern PROJECT_LITERAL = Pattern.compile(
            "(?i)project_id\\s*(?:=|in)\\s*\\(?\\s*([0-9][0-9,\\s]*)");
    private static final Pattern HAS_ROW_LIMIT = Pattern.compile("(?i)\\b(limit|fetch\\s+first|rownum)\\b");

    private final JdbcTemplate jdbcTemplate;
    private final OperationLogService operationLogService;

    public AiSqlQueryService(JdbcTemplate jdbcTemplate, OperationLogService operationLogService) {
        this.jdbcTemplate = jdbcTemplate;
        this.operationLogService = operationLogService;
    }

    /**
     * 校验并执行一条候选 SQL。
     *
     * @param rawSql AI 生成的 SQL（可能带换行）
     * @return rows / columns / rowCount / truncated / caliber / data_time
     */
    public Map<String, Object> query(String rawSql) {
        AiQueryScope scope = AiQueryScopeContext.get();
        if (scope == null) {
            throw AiQueryException.unauthorized("缺少作用域（scope_token 无效或已过期）");
        }
        String sql = guard(rawSql, scope);
        long started = System.currentTimeMillis();
        Map<String, Object> result;
        try {
            result = execute(sql);
        } catch (AiQueryException e) {
            audit(scope, sql, 0, System.currentTimeMillis() - started, "拒绝：" + e.getMessage());
            throw e;
        } catch (Exception e) {
            audit(scope, sql, 0, System.currentTimeMillis() - started, "失败：" + e.getMessage());
            throw AiQueryException.badRequest("SQL 执行失败：" + e.getMessage()
                    + "（请检查表名/列名是否符合本项目的数据结构；本功能只支持只读查询）");
        }
        audit(scope, sql, ((Number) result.get("rowCount")).intValue(),
                System.currentTimeMillis() - started, null);
        return result;
    }

    /** 校验（纯函数，便于单测）：通过则返回可直接执行的 SQL，否则抛 400/403。 */
    String guard(String rawSql, AiQueryScope scope) {
        String sql = rawSql == null ? "" : rawSql.strip();
        if (sql.isEmpty()) {
            throw AiQueryException.badRequest("SQL 不能为空");
        }
        if (sql.contains(";") && !sql.endsWith(";")) {
            throw AiQueryException.badRequest("只允许单条语句（不允许用分号拼接多条 SQL）");
        }
        if (sql.endsWith(";")) {
            sql = sql.substring(0, sql.length() - 1).strip();
        }
        if (sql.contains("--") || sql.contains("/*") || sql.contains("*/")) {
            throw AiQueryException.badRequest("不允许注释");
        }
        String lower = sql.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("select")) {
            throw AiQueryException.badRequest("只允许 SELECT 查询");
        }
        for (String word : FORBIDDEN_WORDS) {
            if (Pattern.compile("(?i)\\b" + word + "\\b").matcher(sql).find()) {
                throw AiQueryException.badRequest("SQL 含有不允许的关键字：" + word);
            }
        }
        // 表白名单：from / join 后的第一个标识符必须是允许的表（子查询里的 from 同样被检查）
        Matcher tm = TABLE_REF.matcher(sql);
        Set<String> referenced = new LinkedHashSet<>();
        while (tm.find()) {
            String table = tm.group(1).toLowerCase(Locale.ROOT);
            referenced.add(table);
            if (!ALLOWED_TABLES.contains(table)) {
                throw AiQueryException.badRequest("不允许查询表「" + table + "」；可查询："
                        + String.join("、", ALLOWED_TABLES.stream().sorted().toList()));
            }
        }
        if (referenced.isEmpty()) {
            throw AiQueryException.badRequest("SQL 里没有识别到 from 子句");
        }
        for (String schema : SYSTEM_SCHEMAS) {
            if (Pattern.compile("(?i)\\b" + schema + "\\.").matcher(sql).find()) {
                throw AiQueryException.badRequest("不允许访问系统库/模式：" + schema);
            }
        }
        // 必须带 project_id 条件（防全表扫描），且字面量必须在本范围内
        if (!lower.contains("project_id")) {
            throw AiQueryException.badRequest("SQL 必须包含 project_id 过滤条件（只允许查询本次授权范围内的项目）");
        }
        Matcher pm = PROJECT_LITERAL.matcher(sql);
        boolean anyLiteral = false;
        while (pm.find()) {
            anyLiteral = true;
            for (String part : pm.group(1).split(",")) {
                String digits = part.replaceAll("[^0-9]", "");
                if (digits.isEmpty()) {
                    continue;
                }
                long id = Long.parseLong(digits);
                if (!scope.projects().contains(id)) {
                    throw AiQueryException.forbidden("SQL 引用了授权范围外的项目 id：" + id);
                }
            }
        }
        if (!anyLiteral) {
            throw AiQueryException.badRequest(
                    "project_id 过滤必须是字面量（如 project_id = 12 或 project_id in (12,13)），不支持子查询/参数");
        }
        if (!HAS_ROW_LIMIT.matcher(sql).find()) {
            sql = "SELECT * FROM (" + sql + ") t WHERE ROWNUM <= " + MAX_ROWS;
        }
        return sql;
    }

    /** 只读连接执行（不污染共享 JdbcTemplate 的全局配置）。 */
    private Map<String, Object> execute(String sql) {
        return jdbcTemplate.execute((ConnectionCallback<Map<String, Object>>) conn -> {
            conn.setReadOnly(true);
            List<Map<String, Object>> rows = new ArrayList<>();
            List<String> columns = new ArrayList<>();
            boolean truncated = false;
            try (Statement st = conn.createStatement()) {
                st.setQueryTimeout(TIMEOUT_SECONDS);
                st.setMaxRows(MAX_ROWS + 1);
                try (ResultSet rs = st.executeQuery(sql)) {
                    ResultSetMetaData md = rs.getMetaData();
                    int count = md.getColumnCount();
                    for (int i = 1; i <= count; i++) {
                        columns.add(md.getColumnLabel(i));
                    }
                    while (rs.next()) {
                        if (rows.size() >= MAX_ROWS) {
                            truncated = true;
                            break;
                        }
                        Map<String, Object> row = new LinkedHashMap<>();
                        for (int i = 1; i <= count; i++) {
                            row.put(columns.get(i - 1), rs.getObject(i));
                        }
                        rows.add(row);
                    }
                }
            } finally {
                conn.setReadOnly(false);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("rows", rows);
            out.put("columns", columns);
            out.put("rowCount", rows.size());
            out.put("truncated", truncated);
            out.put("caliber", "受限 SQL 查询：只读、表白名单（project/contract/payment/project_phase/"
                    + "project_division/attachment）、行数上限 " + MAX_ROWS + "、超时 " + TIMEOUT_SECONDS + "s；"
                    + "结果仅供问答引用，不作为系统事实的权威口径（权威口径以业务页面为准）");
            out.put("data_time", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            return out;
        });
    }

    private void audit(AiQueryScope scope, String sql, int rowCount, long elapsedMs, String note) {
        try {
            String detail = "AI SQL 查询：sql=" + truncate(sql, SQL_DIGEST_CHARS)
                    + "，范围=" + scope.describe()
                    + "，返回 " + rowCount + " 行，耗时 " + elapsedMs + "ms"
                    + (note == null ? "" : "，" + note);
            Long projectId = scope.projects().size() == 1 ? scope.projects().get(0) : null;
            operationLogService.log(projectId == null ? "AI" : "PROJECT", projectId, "AI_SQL_QUERY",
                    detail, scope.userId(), scope.userName());
        } catch (Exception e) {
            log.warn("[ai-sql] 留痕失败（不影响查询结果）：{}", e.toString());
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }
}
