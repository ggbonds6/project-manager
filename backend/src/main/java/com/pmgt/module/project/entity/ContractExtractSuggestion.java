package com.pmgt.module.project.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 合同要素抽取的「待确认建议」（V22，2026-11-06）。
 *
 * <p>一行 = 某份附件被解析后，模型从里面抽出来的一组合同字段。**不是合同本身**，
 * 只是一份"建议书"：用户在合同页对比现值与抽取值，勾选后才写进 {@code contract}。
 *
 * <p>为什么不直接改合同：见迁移脚本 V22 的注释（时间差 / 可追溯 / 不误伤）。
 */
@Data
@TableName("contract_extract_suggestion")
public class ContractExtractSuggestion implements Serializable {

    public static final String PENDING = "PENDING";
    public static final String APPLIED = "APPLIED";
    public static final String REJECTED = "REJECTED";

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 归属合同。**允许为空**（V23）：附件所在项目还没有合同时，抽取结果先落成"项目级待归属建议"，
     * 由用户在合同页选择归入哪份合同（或先登记合同）。空值不是异常，是"待认领"。
     */
    private Long contractId;

    /** 附件所属项目（V23）：无归属建议按它查询与展示。 */
    private Long projectId;
    private Long attachmentId;
    private String docId;

    /**
     * 抽取值（JSON 数组）：{@code [{"key","label","newValue","oldValue","page"}]}。
     *
     * <p>为什么整存一列而不是拆成子表：一次抽取是一次快照，读取永远"整条看"，
     * 从不按字段反查；拆表只会把一次读写变成 N 次。
     */
    private String fieldsJson;

    private String status;
    /** 来源说明（文件名 / 页数 / 抽取时间），展示在确认弹窗顶部。 */
    private String sourceNote;
    private LocalDateTime createTime;
    private LocalDateTime applyTime;
    private String applyUser;
}
