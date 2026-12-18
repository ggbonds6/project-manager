package com.pmgt.module.attach.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 附件查重（V25）：**同一项目内**是否已经存在同一份文件。
 *
 * <p>为什么单独一个服务而不是塞进上传 Service：查重有三个入口（上传前预检、上传受理时复核、
 * 将来批量导入），逻辑必须一处；而且它是纯查询，没有副作用，适合独立测试。
 *
 * <p><b>去重范围只到项目</b>：
 * <ul>
 *   <li>跨项目同一份文件是**合法**的（合同复印件进多个项目，各有归属、各自可删）；</li>
 *   <li>若两个附件共享同一个 {@code ai_doc_id}，引用会挂错、删一个会级联清掉另一个的索引，
 *       所以查重只能落在"附件层"，不能把文档合体。</li>
 * </ul>
 */
@Service
public class AttachmentDedupeService {

    /** 命中的已有附件（回给前端做"复用/仍然上传"的提示） */
    public record Hit(Long attachmentId, String fileName, String bizType, Long bizId, LocalDateTime uploadTime) {
    }

    private final AttachmentMapper attachmentMapper;

    public AttachmentDedupeService(AttachmentMapper attachmentMapper) {
        this.attachmentMapper = attachmentMapper;
    }

    /**
     * 在项目内查同指纹的附件。
     *
     * @param projectId 项目 id；为空时**不查**（没有项目维度就无法界定"重复"，宁可不判）
     * @param sha1      内容 SHA-1（十六进制，大小写不敏感）
     * @return 命中的最早一条；无命中返回空
     */
    public Optional<Hit> findInProject(Long projectId, String sha1) {
        if (projectId == null || !StringUtils.hasText(sha1)) {
            return Optional.empty();
        }
        Attachment hit = attachmentMapper.selectOne(new LambdaQueryWrapper<Attachment>()
                .eq(Attachment::getProjectId, projectId)
                .eq(Attachment::getContentSha1, sha1.trim().toLowerCase())
                .orderByAsc(Attachment::getId)
                .last("FETCH FIRST 1 ROW ONLY"));
        if (hit == null) {
            return Optional.empty();
        }
        return Optional.of(new Hit(hit.getId(), hit.getFileName(), hit.getBizType(), hit.getBizId(),
                hit.getUploadTime()));
    }
}
