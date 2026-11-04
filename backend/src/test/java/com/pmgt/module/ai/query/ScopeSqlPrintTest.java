package com.pmgt.module.ai.query;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.ai.TestTableInfoInitializer;
import org.junit.jupiter.api.Test;

import java.util.List;

/** 复现 AiScopeResolver.listByProject 的 SQL 生成（不连库，只看 WHERE 片段与参数）。 */
class ScopeSqlPrintTest {

    @Test
    void printListByProjectSql() {
        TestTableInfoInitializer.init();
        Long projectId = 66L;
        List<Long> subTree = List.of(66L);

        LambdaQueryWrapper<Attachment> qw = new LambdaQueryWrapper<Attachment>()
                .orderByDesc(Attachment::getUploadTime)
                .orderByDesc(Attachment::getId);
        // 与 AiScopeResolver.listByProject 中新增的 or 分支一致
        qw.or(o -> o.in(Attachment::getProjectId, subTree));
        // 与既有四类归属一致
        qw.and(w -> {
            w.eq(Attachment::getBizType, "PROJECT").eq(Attachment::getBizId, projectId);
            w.or(o -> o.eq(Attachment::getBizType, "PROJECT_PHASE").in(Attachment::getBizId, List.of(593L)));
            w.or(o -> o.eq(Attachment::getBizType, "PAYMENT").in(Attachment::getBizId, List.of(271L, 272L)));
            w.or(o -> o.eq(Attachment::getBizType, "CONTRACT").in(Attachment::getBizId, List.of(105L)));
        });

        System.out.println("=== WHERE 片段 ===");
        System.out.println(qw.getSqlSegment());
        System.out.println("=== 参数 ===");
        System.out.println(qw.getParamNameValuePairs());
    }
}
