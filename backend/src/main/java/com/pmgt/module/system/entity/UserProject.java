package com.pmgt.module.system.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.pmgt.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 用户-项目数据权限分配：一行 = 把一个项目分配给一个用户。
 *
 * <p>管理端「全量覆盖」式保存（先删后插）；查询侧由 {@code ProjectScopeService}
 * 展开为「分配项目 + 全部子孙」的可见集合。历史分配（deleted=1）不参与计算。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("user_project")
public class UserProject extends BaseEntity {

    private Long userId;
    private Long projectId;
}
