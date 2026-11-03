package com.pmgt.module.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pmgt.module.system.entity.UserProject;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserProjectMapper extends BaseMapper<UserProject> {

    /**
     * 物理删除某用户的全部分配。
     *
     * <p>为什么不用逻辑删除：表上有唯一索引 {@code uk_user_project(user_id, project_id)}，
     * 逻辑删除的旧行会一直占着索引位——同一 (user, project) 第二次分配就会撞唯一约束。
     * 分配记录没有留痕价值（操作日志里已记录 USER_PROJECT 变更），物理删即可。
     */
    @Delete("DELETE FROM user_project WHERE user_id = #{userId}")
    int deleteByUserId(@Param("userId") Long userId);
}
