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
        // 与简化后的 AiScopeResolver.listByProject 一致：只按 project_id（含直接子项目）
        qw.in(Attachment::getProjectId, List.of(66L));
        System.out.println("=== 参数 ===");
        System.out.println(qw.getParamNameValuePairs());
    }
}
