package com.pmgt.common.config;

import com.baomidou.mybatisplus.extension.plugins.inner.InnerInterceptor;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Invocation;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.util.regex.Pattern;

/**
 * 空集合 IN 兜底拦截器（崖山适配）：
 * 把 MyBatis-Plus 空集合生成的 {@code IN ()} 改写为 {@code IN (NULL)}。
 *
 * <p>为什么需要：{@code QueryWrapper.in(column, 空集合)} 会生成 {@code IN ()}——
 * MySQL 8 同样报语法错，但过去库里始终有数据、空集合场景没被触发过；
 * 清空工作空间后（2026-11-03）{@code /api/dashboard} 的"我的待办"查询
 * {@code project_id IN ()} 在崖山上炸出 {@code YAS-04213 expression expected}，
 * 接口统一返回"系统繁忙"。逐个调用点修需要改动 30+ 处且以后还会漏，
 * 所以在这里统一兜底：{@code IN (NULL)} 在 Oracle/崖山语义下恒为假（x IN (NULL) 结果 UNKNOWN），
 * 与"空集合 = 不匹配任何行"的业务语义完全一致。
 *
 * <p>实现说明：只做正则替换（{@code \bIN\s*\(\s*\)}），不引入 JSqlParser 解析整棵语法树——
 * MP 生成的 SQL 里不会出现字符串字面量恰为 "IN ()" 的正常业务场景（字面量里若有也是 LIKE/=
 * 的参数值，占位符在 prepare 阶段尚未填充，不影响）。
 */
public class EmptyInFixInterceptor implements InnerInterceptor {

    private static final Pattern EMPTY_IN = Pattern.compile("\\bIN\\s*\\(\\s*\\)", Pattern.CASE_INSENSITIVE);

    @Override
    public void beforePrepare(StatementHandler statementHandler, Connection connection, Integer transactionTimeout) {
        BoundSql boundSql = statementHandler.getBoundSql();
        String sql = boundSql.getSql();
        if (sql == null || !EMPTY_IN.matcher(sql).find()) {
            return;
        }
        String fixed = EMPTY_IN.matcher(sql).replaceAll("IN (NULL)");
        try {
            Field field = BoundSql.class.getDeclaredField("sql");
            field.setAccessible(true);
            field.set(boundSql, fixed);
        } catch (ReflectiveOperationException e) {
            // 反射失败不阻断业务：保持原 SQL（崖山会按原样报错，与未加拦截器一致）
        }
    }
}
