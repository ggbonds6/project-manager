package com.pmgt.module.ai.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pmgt.common.exception.BizException;
import com.pmgt.module.ai.config.AiHttpClientConfig;
import com.pmgt.module.ai.config.AiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * AI 能力服务（ai-backend）的 HTTP 客户端——本系统的<b>适配层</b>。
 *
 * <h2>它负责什么</h2>
 * <ol>
 *   <li><b>唯一知道 AI 服务原始契约的地方</b>：字段名是 snake_case（{@code doc_id} /
 *       {@code page_no}，任务的 {@code percent}）还是 camelCase、枚举是 {@code PARSING}
 *       还是 {@code RUNNING}，都在这里翻译；Service / Controller / 前端一律只认 §9 的契约。</li>
 *   <li><b>把「不可用」与「业务错误」分开</b>：连不上 / 超时 / 5xx / 响应不可解析
 *       一律抛 {@link AiUnavailableException}（明确报错，<b>绝不降级成「未找到」</b>）；
 *       4xx 与响应 {@code code≠0} 是 AI 服务的业务拒绝，抛 {@link BizException} 原样带出原因。</li>
 *   <li><b>两个超时</b>：问答走 60s 的 client，其余走 10s 的 client
 *       （见 {@link AiHttpClientConfig} 里为什么必须分开）。</li>
 * </ol>
 *
 * <h2>为什么返回 {@code Map}/{@code List} 而不是 DTO</h2>
 * 见 {@link AiJson} 的类注释：AI 服务契约正在演进（例如新增 {@code citations} 字段），
 * Map 读取对新增字段免疫，且能区分「字段缺失」与「字段为空」——后者是本次实现的要求
 * （缺 {@code citations} 时给空数组，不允许伪造）。
 */
@Component
public class AiServiceClient {

    private static final Logger log = LoggerFactory.getLogger(AiServiceClient.class);

    /** 只用于读错误响应体的 detail（仓库已有 Jackson，不额外引依赖）。 */
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    /** AI 服务的成功码（与主系统一致：0 为成功）。 */
    private static final int CODE_OK = 0;

    private final AiProperties props;
    private final AiInstanceRegistry registry;
    private final AiRestClients clients;

    public AiServiceClient(AiProperties props,
                           AiInstanceRegistry registry,
                           AiRestClients clients) {
        this.props = props;
        this.registry = registry;
        this.clients = clients;
    }

    /**
     * 在**某一台实例**上执行调用（MS2 的核心包装）。
     *
     * <p>三件事必须同时成立，否则双副本会出问题：
     * <ol>
     *   <li><b>名额配对</b>：{@code acquire}/{@code release} 必须在 try/finally 里成对，
     *       否则 in-flight 虚高，LB 会长期偏向另一台（这就是"越跑越偏"的典型成因）；</li>
     *   <li><b>只有"不可达"才摘除</b>：{@link BizException} 是 AI 服务<b>明确拒绝</b>
     *       （4xx + detail），换台也一样，摘除只会误伤健康实例——
     *       这个坑在"4xx 被当成服务不可用"时已经踩过一次；</li>
     *   <li><b>可重试的才换台</b>：读接口与单次写都幂等；{@code submitParse} 不行——
     *       multipart 的 {@code InputStream} 已被消费，重发会传空文件（由调用方重新开流才算真修复）。</li>
     * </ol>
     *
     * @param chat      用长超时客户端（问答/深探）
     * @param retryable 失败后允许换一台重试一次
     */
    private <T> T on(String action, boolean chat, boolean retryable, java.util.function.Function<RestClient, T> fn) {
        String url = registry.acquire();
        try {
            try {
                T result = fn.apply(chat ? clients.chat(url) : clients.fast(url));
                registry.markUp(url);
                return result;
            } catch (RuntimeException e) {
                if (isBusinessReject(e)) {
                    throw e;
                }
                registry.markDown(url);
                if (!retryable || !registry.aliveOthers(url)) {
                    throw e;
                }
                String alt = registry.acquire();
                if (alt.equals(url)) {
                    throw e;
                }
                try {
                    T result = fn.apply(chat ? clients.chat(alt) : clients.fast(alt));
                    registry.markUp(alt);
                    return result;
                } catch (RuntimeException e2) {
                    if (!isBusinessReject(e2)) {
                        registry.markDown(alt);
                    }
                    throw e2;
                } finally {
                    registry.release(alt);
                }
            }
        } finally {
            registry.release(url);
        }
    }

    /** 业务拒绝（4xx + 明确 detail）不是实例故障：换台、摘除都没有意义。 */
    private static boolean isBusinessReject(RuntimeException e) {
        return e instanceof BizException && !(e instanceof AiUnavailableException);
    }

    // ══════════════════════════════════════════════════════════════════
    // 具体接口
    // ══════════════════════════════════════════════════════════════════

    /**
     * 服务自检 {@code GET /health?with_ocr=&with_llm=&with_vec=}。
     *
     * <p>默认只探 OCR（代价小），与 AI 服务自身的默认一致：大模型探活要真发一次请求，
     * 失败要等十几秒，不该被一个「服务自检」请求拖住。
     *
     * <p><b>深探走长超时 client</b>：{@code with_llm}/{@code with_vec} 会真的 ping 平台大模型与
     * 向量网关（实测几秒到十几秒），10s 读超时的快速 client 会把探活掐断并误报成
     * 「无法连接 AI 能力服务」——那正是想让用户看见模型状态时最不该出现的结论。
     * 只探 OCR 时仍走快速 client，保持「页面一打开就出结论」。
     *
     * <p>注意该接口是<b>字面量</b>响应（{@code {code,service,version,config,ocr,...}}），
     * 不套 {@code {code,data}}，所以这里不做 data 解包。
     */
    public Map<String, Object> health(boolean withOcr, boolean withLlm, boolean withVec) {
        // 深探走长超时：with_llm/with_vec 会真的 ping 平台大模型与向量网关（几秒到十几秒），
        // 10s 读超时会把探活掐断并误报成「无法连接 AI 能力服务」。
        boolean longCall = withLlm || withVec;
        return on("健康探活", longCall, true, c -> call("健康探活", () -> statusHandler("健康探活", c.get()
                .uri(uri -> uri.path("/health")
                        .queryParam("with_ocr", withOcr)
                        .queryParam("with_llm", withLlm)
                        .queryParam("with_vec", withVec)
                        .build())
                .retrieve())
                .body(mapType())));
    }

    /** 文档库列表 {@code GET /documents}（无分页参数，主系统侧再做过滤与分页）。 */
    public List<Map<String, Object>> listDocuments() {
        return on("文档列表", false, true, c -> dataList("文档列表", () -> statusHandler("文档列表", c.get()
                .uri("/documents")
                .retrieve())
                .body(mapType())));
    }

    /** 文档详情 {@code GET /documents/{docId}}（含逐页原文）。 */
    public Map<String, Object> getDocument(String docId) {
        return on("文档详情", false, true, c -> dataObject("文档详情", () -> statusHandler("文档详情", c.get()
                .uri("/documents/{docId}", docId)
                .retrieve())
                .body(mapType())));
    }

    /** 删除文档 {@code DELETE /documents/{docId}}。 */
    public void deleteDocument(String docId) {
        on("删除文档", false, true, c -> call("删除文档", () -> statusHandler("删除文档", c.delete()
                .uri("/documents/{docId}", docId)
                .retrieve())
                .body(mapType())));
    }

    /** 上传解析任务列表 {@code GET /upload-tasks}。 */
    public List<Map<String, Object>> listTasks() {
        return on("任务列表", false, true, c -> dataList("任务列表", () -> statusHandler("任务列表", c.get()
                .uri("/upload-tasks")
                .retrieve())
                .body(mapType())));
    }

    /** 上传解析任务详情 {@code GET /upload-tasks/{taskId}}。 */
    public Map<String, Object> getTask(String aiTaskId) {
        return on("任务详情", false, true, c -> dataObject("任务详情", () -> statusHandler("任务详情", c.get()
                .uri("/upload-tasks/{taskId}", aiTaskId)
                .retrieve())
                .body(mapType())));
    }

    /**
     * 扇出**所有实例**的任务列表并按 {@code task_id} 合并（缺陷 A，MS2）。
     *
     * <p>为什么必须扇出：{@code AI 服务的任务列表只保留本进程最近 100 条}
     * （见它自己的注释），双副本时 87 上跑的任务在 88 的列表里根本不存在。
     * 改造前主系统只问一台，于是"另一台的正常任务"会被 {@code applyRemote(null)} 判死——
     * 用户看到"解析失败"就去重传，产生重复文档与重复向量。<b>这是会污染数据的缺陷，不是显示问题。</b>
     *
     * <p>合并优先级 {@code DONE > PARTIAL > FAILED > RUNNING > QUEUED}：
     * 同一 {@code task_id} 只可能由一台真正处理（推送模式下一台拿到），理论上不会冲突；
     * 但"抢占式领取"上线后可能短暂双跑，取更靠后的状态比按实例顺序取更符合直觉。
     *
     * @return {@code allResponded=false} 时调用方<b>不许</b>把"查不到"当成"任务不存在"
     */
    public TaskFanout listTasksAcross() {
        Map<String, Map<String, Object>> merged = new LinkedHashMap<>();
        List<String> unreachable = new ArrayList<>();
        List<String> instances = registry.urls();
        for (String url : instances) {
            if (registry.isDown(url)) {
                // 被摘除的实例本身就不该参与"有没有这条任务"的判断
                unreachable.add(url);
                continue;
            }
            try {
                List<Map<String, Object>> rows = onInstance(url, false, c -> dataList("任务列表", () ->
                        statusHandler("任务列表", c.get().uri("/upload-tasks").retrieve()).body(mapType())));
                for (Map<String, Object> row : rows) {
                    String id = AiJson.text(row, "task_id");
                    if (id.isBlank()) {
                        continue;
                    }
                    Map<String, Object> exists = merged.get(id);
                    if (exists == null || rank(AiJson.text(row, "status")) > rank(AiJson.text(exists, "status"))) {
                        Map<String, Object> copy = new LinkedHashMap<>(row);
                        copy.put("_instance", url);
                        merged.put(id, copy);
                    }
                }
            } catch (RuntimeException e) {
                log.warn("[ai] 任务对账：实例 {} 暂不可达：{}", url, e.getMessage());
                unreachable.add(url);
            }
        }
        return new TaskFanout(merged, unreachable.isEmpty(), unreachable, instances);
    }

    /**
     * 逐台查询单个任务（缺陷 A 的单条路径）。
     *
     * <p>{@code task=null} 且 {@code allResponded=true} 才是"确实不存在"；
     * 有实例不可达时 {@code allResponded=false}，调用方必须保持原状（下轮再问）。
     */
    public TaskLookup getTaskAcross(String aiTaskId) {
        List<String> unreachable = new ArrayList<>();
        for (String url : registry.urls()) {
            if (registry.isDown(url)) {
                unreachable.add(url);
                continue;
            }
            try {
                Map<String, Object> row = onInstance(url, false, c -> dataObject("任务详情", () ->
                        statusHandler("任务详情", c.get().uri("/upload-tasks/{taskId}", aiTaskId).retrieve())
                                .body(mapType())));
                if (row != null && !row.isEmpty()) {
                    return new TaskLookup(row, unreachable.isEmpty(), unreachable);
                }
            } catch (RuntimeException e) {
                if (isBusinessReject(e)) {
                    // 4xx = 这一台没有这个任务（它只保留最近 100 条），继续问下一台
                    continue;
                }
                log.warn("[ai] 任务详情：实例 {} 暂不可达：{}", url, e.getMessage());
                unreachable.add(url);
            }
        }
        return new TaskLookup(null, unreachable.isEmpty(), unreachable);
    }

    /** 在**指定实例**上执行（扇出对账用：不走 LB，也不重试——对账要的是全量视图）。 */
    private <T> T onInstance(String url, boolean chat, java.util.function.Function<RestClient, T> fn) {
        try {
            return fn.apply(chat ? clients.chat(url) : clients.fast(url));
        } catch (RuntimeException e) {
            if (!isBusinessReject(e)) {
                registry.markDown(url);
            }
            throw e;
        }
    }

    private static int rank(String status) {
        return switch (status == null ? "" : status) {
            case "DONE" -> 5;
            case "PARTIAL" -> 4;
            case "FAILED" -> 3;
            case "RUNNING" -> 2;
            case "QUEUED" -> 1;
            default -> 0;
        };
    }

    /**
     * 扇出对账的结果。
     *
     * @param tasks        合并后的任务（{@code task_id} → 条目，可能带 {@code _instance}）
     * @param allResponded 是否**所有**实例都给出了答复（false = 有过不去的，不许据此判死）
     * @param unreachable  没答复的实例
     * @param instances    配置里的全部实例（便于日志说明"问了几台"）
     */
    public record TaskFanout(Map<String, Map<String, Object>> tasks,
                             boolean allResponded,
                             List<String> unreachable,
                             List<String> instances) {
    }

    /** 单任务查询的结果（同 {@link TaskFanout} 的口径）。 */
    public record TaskLookup(Map<String, Object> task, boolean allResponded, List<String> unreachable) {
    }

    /**
     * 提交解析 {@code POST /upload-tasks}（multipart: file）。
     *
     * <p>用 AI 服务的<b>任务</b>接口而不是同步的 {@code POST /documents}：
     * 扫描件解析要几十秒到几分钟（AI 服务自己的注释写明「同步接口必然被超时打断」），
     * 主系统代理层不该把用户请求挂在那里等。
     *
     * <p>用 {@link InputStreamResource} 直传而不是 {@code ByteArrayResource}：
     * 附件上限 500MB，整份读进堆内存既浪费又危险。{@code contentLength()} 返回 -1
     * 明确走 chunked，避免 Spring 为了算长度把流缓冲起来。
     */
    public Map<String, Object> submitParse(String filename, String contentType, InputStream content) {
        return submitParse(filename, contentType, content, null, null);
    }

    /**
     * 提交解析（<b>带流水线标识</b>；不带附件归属，等价于调用下面的 6 参版本且 {@code attachmentId=null}）。
     *
     * <p>为什么要带 {@code run_id}：AI 侧的五阶段上报只认主系统的 {@code run-<taskId>}
     * （{@code AiPipelineRunLookup}）。不传的话 AI 会自建 {@code upload-<uuid>}，
     * 主系统一律 400 拒收，而 400 又被"上报 best-effort"吞掉 —— 表现就是
     * "任务跑完了、任务流一片空白"。{@code project_id} 则是 L1 闸门按项目公平调度的维度。
     *
     * <p>两者都是可选字段：老版本 AI 服务（不认识这两个参数）照旧只读 {@code file}，不会报错。
     */
    public Map<String, Object> submitParse(String filename, String contentType, InputStream content,
                                           String runId, Long projectId) {
        return submitParse(filename, contentType, content, runId, projectId, null);
    }

    /**
     * 提交解析（<b>带附件归属</b>，当前生产路径）。
     *
     * <p>为什么要把 {@code attachment_id} 传到 AI 侧：它决定 AI 侧 doc_id 的<b>归属维度</b>
     * （{@code sha1(att:<id>|内容sha1|pipeline_rev)}）。doc_id 若只由内容哈希决定，
     * 「同一份合同复印件挂在两个项目/两个附件下」会共用一个文档：
     * ① {@code attachment.ai_doc_id} 只能指向一处，引用回填必然错挂；
     * ② 重新解析/删除其中一条会连带清掉另一条的切片与产物，附件"突然搜不到了"。
     * 这个事实只有主系统知道，所以必须显式下发。
     */
    public Map<String, Object> submitParse(String filename, String contentType, InputStream content,
                                           String runId, Long projectId, Long attachmentId) {
        String safeName = filename == null || filename.isBlank() ? "file" : filename;
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", new InputStreamResource(content) {
            @Override
            public String getFilename() {
                return safeName;
            }

            @Override
            public long contentLength() {
                return -1;
            }
        }).contentType(MediaType.parseMediaType(contentType));
        if (runId != null && !runId.isBlank()) {
            builder.part("run_id", runId).contentType(MediaType.TEXT_PLAIN);
        }
        if (projectId != null) {
            builder.part("project_id", String.valueOf(projectId)).contentType(MediaType.TEXT_PLAIN);
        }
        if (attachmentId != null) {
            builder.part("attachment_id", String.valueOf(attachmentId)).contentType(MediaType.TEXT_PLAIN);
        }
        MultiValueMap<String, org.springframework.http.HttpEntity<?>> parts = builder.build();

        // ⚠️ retryable=false：multipart 的 InputStream 已被消费，换台重发会传空文件
        return on("提交解析任务", false, false, c -> dataObject("提交解析任务", () -> statusHandler("提交解析任务", c.post()
                .uri("/upload-tasks")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts)
                .retrieve())
                .body(mapType())));
    }

    /**
     * 合同要素抽取（{@code POST /analyze}）：把一份合同类附件交给 AI 侧做一次结构化抽取。
     *
     * <p>返回 {@code data} 段（含 {@code markdown} 与 {@code doc}/{@code llm} 元信息）。
     * 提示词由调用方给（{@code instruction}），主系统只负责"抽什么字段"，
     * 具体怎么问模型属于 AI 侧的实现细节——但反过来把字段映射放在 AI 侧，
     * 主系统就失去了对"哪些字段能自动填"的控制权，也不利于审计。
     *
     * <p>⚠️ {@code retryable=false}：multipart 的 {@code InputStream} 已被消费，换台重发会传空文件。
     * ⚠️ 走长超时（chat）：抽取是一次大模型调用，几秒到一两分钟。
     */
    public Map<String, Object> analyze(String filename, String contentType, InputStream content,
                                       String instruction) {
        String safeName = filename == null || filename.isBlank() ? "file" : filename;
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", new InputStreamResource(content) {
            @Override
            public String getFilename() {
                return safeName;
            }

            @Override
            public long contentLength() {
                return -1;
            }
        }).contentType(MediaType.parseMediaType(
                contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType));
        if (instruction != null && !instruction.isBlank()) {
            builder.part("instruction", instruction).contentType(MediaType.TEXT_PLAIN);
        }
        MultiValueMap<String, org.springframework.http.HttpEntity<?>> parts = builder.build();
        return on("合同要素抽取", true, false, c -> dataObject("合同要素抽取", () -> statusHandler("合同要素抽取", c.post()
                .uri("/analyze")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts)
                .retrieve())
                .body(mapType())));
    }

    /**
     * 对**已解析文档**做抽取（{@code POST /documents/{docId}/extract}）—— 合同要素回填走这条。
     *
     * <p>为什么不用 {@link #analyze}：那条要把文件重新传一遍，AI 侧会把 OCR 再跑一次。
     * 合同类附件在上传阶段已经解析过（全文+页码都已入库），为抽几个字段重跑 30 页扫描件的 OCR
     * 完全是浪费（实测 1.3~1.7s/页）。这条只发 docId，AI 侧读已存文本，只剩一次大模型调用。
     *
     * <p>{@code retryable=true}：请求体只有 docId 与提示词，没有一次性流，换台重发是安全的。
     */
    public Map<String, Object> extractFromDoc(String docId, String instruction) {
        org.springframework.util.LinkedMultiValueMap<String, String> form =
                new org.springframework.util.LinkedMultiValueMap<>();
        form.add("instruction", instruction == null ? "" : instruction);
        return on("合同要素抽取", true, true, c -> dataObject("合同要素抽取", () -> statusHandler("合同要素抽取",
                c.post()
                        .uri("/documents/{docId}/extract", docId)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(form)
                        .retrieve())
                .body(mapType())));
    }

    /**
     * 问答 {@code POST /chat}。
     *
     * <p>请求体字段名用 <b>{@code doc_ids}</b>（snake_case）：AI 服务侧正在把该字段改成
     * 「{@code doc_ids} 为主名 + {@code docIds} 作为 {@code @JsonAlias} 两种都收」，
     * 发 {@code doc_ids} 在改动前后都能命中，是最稳的选择。
     *
     * <p>{@code docIds} 必须<b>显式传入</b>（哪怕空列表也不发 null）：AI 服务把
     * 「空/缺失」解释成「检索全部文档」，那等于绕开主系统的权限收口。
     * 空列表由调用方在服务层直接拦掉，不会走到这里。
     */
    public Map<String, Object> chat(String question, List<String> docIds,
                                    List<Map<String, Object>> history, Integer topK) {
        return chat(question, docIds, history, topK, null);
    }

    /**
     * 问答 {@code POST /chat}（带 P2 受控查询通道）。
     *
     * @param bizQuery §11.2 的 {@code biz_query}：{@code {url, scope_token, entities}}；
     *                 <b>null 时该字段完全不出现</b>——AI 侧据此不注册 {@code query_business_data} 工具，
     *                 行为与引入 P2 前逐字一致（§11.7 验收第 4 条）。
     *                 字段名用 snake_case {@code biz_query}，与 {@code doc_ids} 同一套 RPC 约定。
     */
    public Map<String, Object> chat(String question, List<String> docIds,
                                    List<Map<String, Object>> history, Integer topK,
                                    Map<String, Object> bizQuery) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("question", question);
        body.put("doc_ids", docIds == null ? List.of() : docIds);
        if (history != null && !history.isEmpty()) {
            body.put("history", history);
        }
        if (topK != null) {
            // ⚠️ AI 服务的 ChatIn 目前没有 topK 字段（Jackson 默认忽略未知字段，不报错）。
            // 这里按 §9 契约透传：等 AI 服务支持后无需改本层，现在传了也没有副作用。
            body.put("top_k", topK);
        }
        if (bizQuery != null && !bizQuery.isEmpty()) {
            body.put("biz_query", bizQuery);
        }
        return on("问答", true, true, c -> dataObject("问答", () -> statusHandler("问答", c.post()
                .uri("/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve())
                .body(mapType())));
    }

    /**
     * 重建索引的目标实例（MS2）。
     *
     * <p>为什么必须**固定一台**而不是每次走 LB：重建任务的 {@code jobId} 与进度都只存在于
     * 启动它的那个进程里（锁是共享的，job 表不是）。第一次 POST 落在 A、第二次 GET 落到 B，
     * 用户看到的永远是"查不到这个任务"。
     *
     * <p>优先用 {@code PM_AI_REINDEX_INSTANCE}；留空取实例列表第一台（配置顺序固定 ⇒ 天然粘住）。
     * 这比"LB 选一台再记住"更可预测，代价是多写一行配置就能指定机器。
     */
    private String reindexTarget() {
        List<String> urls = registry.urls();
        String pinned = props.getReindexInstance();
        if (pinned != null && !pinned.isBlank()) {
            String normalized = pinned.trim().replaceAll("/+$", "");
            if (urls.contains(normalized)) {
                return normalized;
            }
            log.warn("[ai] PM_AI_REINDEX_INSTANCE={} 不在实例列表里，回落到第一台", pinned);
        }
        return urls.isEmpty() ? props.getBaseUrl() : urls.get(0);
    }

    /** 触发全量重建（MS2 主系统代理入口，admin 专用）。 */
    public Map<String, Object> reindex(boolean force) {
        String url = reindexTarget();
        // 不可重试：换个实例重发会启动第二个重建任务（锁会 409，但错误信息会变得莫名其妙）
        return onInstance(url, false, c -> dataObject("重建索引", () -> statusHandler("重建索引", c.post()
                .uri(uri -> uri.path("/admin/reindex").queryParam("force", force).build())
                .retrieve())
                .body(mapType())));
    }

    /** 重建任务列表（转给同一实例）。 */
    public List<Map<String, Object>> listReindexJobs() {
        String url = reindexTarget();
        return onInstance(url, false, c -> dataList("重建任务列表", () -> statusHandler("重建任务列表",
                c.get().uri("/admin/reindex").retrieve()).body(mapType())));
    }

    /** 重建任务进度（转给同一实例）。 */
    public Map<String, Object> getReindexJob(String jobId) {
        String url = reindexTarget();
        return onInstance(url, false, c -> dataObject("重建任务进度", () -> statusHandler("重建任务进度",
                c.get().uri("/admin/reindex/{jobId}", jobId).retrieve()).body(mapType())));
    }

    /** 取消重建任务（转给同一实例）。 */
    public Map<String, Object> cancelReindex(String jobId) {
        String url = reindexTarget();
        return onInstance(url, false, c -> dataObject("取消重建", () -> statusHandler("取消重建",
                c.post().uri("/admin/reindex/{jobId}/cancel", jobId).retrieve()).body(mapType())));
    }

    /** 配置里的基址（供自检展示，不回显令牌）。 */
    public String baseUrl() {
        return props.getBaseUrl();
    }

    /** 健康探针的短超时（秒），供上层在提示语里说明「为什么这么快就失败了」。 */
    public int fastTimeoutSeconds() {
        return props.getTimeoutSeconds();
    }

    // ══════════════════════════════════════════════════════════════════
    // 统一调用与异常翻译
    // ══════════════════════════════════════════════════════════════════

    private static ParameterizedTypeReference<Map<String, Object>> mapType() {
        return new ParameterizedTypeReference<>() {
        };
    }

    /** 只发请求、不解包（{@code /health} 与「不关心返回体」的删除用）。 */
    private Map<String, Object> call(String action, Supplier<Map<String, Object>> request) {
        return unwrapCode(action, execute(action, request));
    }

    /** 取 {@code data} 段（对象；如 {@code /documents/{id}}、{@code /upload-tasks/{id}}、{@code /chat}）。 */
    private Map<String, Object> dataObject(String action, Supplier<Map<String, Object>> request) {
        return AiJson.asMap(unwrapCode(action, execute(action, request)).get("data"));
    }

    /**
     * 取 {@code data} 段（数组；如 {@code GET /documents}、{@code GET /upload-tasks}）。
     *
     * <p>响应仍是信封 {@code {"code":0,"data":[...]}}，所以先用 {@code mapType()}
     * 收整份信封——<b>不能</b>直接反序列化到 List，那会因根节点是对象而抛异常
     * （这是「列表接口莫名 500」的典型写法错误）。
     */
    private List<Map<String, Object>> dataList(String action, Supplier<Map<String, Object>> request) {
        return AiJson.asList(unwrapCode(action, execute(action, request)).get("data"));
    }

    /**
     * 发起调用并把「不可用」与「业务错误」翻译成不同异常。
     *
     * <p>{@link BizException}（含 {@link AiUnavailableException}）原样上抛；
     * 连接失败/超时 → 不可用；其它意外 → 也当不可用（对调用方而言「拿不到有效响应」
     * 就是不可用，比一个无信息量的 500「系统繁忙」有用得多）。
     *
     * <p>⚠️ <b>4xx 必须在 {@link #statusHandler(String)} 里就被转成 BizException</b>：
     * {@code RestClient} 对 4xx 默认抛 {@code HttpClientErrorException}，它是
     * {@code RestClientException} 的子类；如果不拦，会被下面的通用分支当成
     * 「AI 不可用」——而「文档不存在」被说成「服务不可用」会把人带偏（实测踩到过）。
     */
    private <T> T execute(String action, Supplier<T> request) {
        try {
            T body = request.get();
            if (body == null) {
                throw new AiUnavailableException(action + "返回空响应体");
            }
            return body;
        } catch (BizException e) {
            // 业务拒绝（含 AiUnavailableException，它是 BizException 的子类）原样上抛：
            // 上层要能区分「不可用（503）」与「业务拒绝（4xx/502）」
            throw e;
        } catch (ResourceAccessException e) {
            log.warn("[ai] {}连接失败: {}", action, e.getMessage());
            throw new AiUnavailableException(
                    action + "连接失败（" + props.getBaseUrl() + "）：" + rootMessage(e), e);
        } catch (Exception e) {
            log.warn("[ai] {}调用异常: {}", action, e.toString());
            throw new AiUnavailableException(action + "调用异常：" + rootMessage(e), e);
        }
    }

    /**
     * 状态码翻译：4xx = AI 服务明确拒绝（业务错误，原样带出 detail），
     * 其余（5xx）交给默认处理后由 {@link #execute} 归为「不可用」。
     */
    private RestClient.ResponseSpec statusHandler(String action, RestClient.ResponseSpec spec) {
        return spec.onStatus(status -> status.is4xxClientError(), (request, response) -> {
            String detail = "";
            try {
                Map<String, Object> body = MAPPER.readValue(response.getBody(), MAP_TYPE);
                detail = AiJson.text(body, "detail");
                if (detail.isBlank()) {
                    detail = AiJson.text(body, "message");
                }
            } catch (Exception ignored) {
                // 读不出结构化错误体就只报状态码，别让"解析错误体失败"掩盖真实错误
            }
            throw new BizException(400, action + "被 AI 服务拒绝（HTTP " + response.getStatusCode().value() + "）："
                    + (detail.isBlank() ? "未提供原因" : detail));
        });
    }

    /**
     * 校验信封的 {@code code}。
     *
     * <p>{@code code} 缺失视为成功：AI 服务的 {@code /health} 是字面量响应，
     * 而 {@code /documents} 等是信封——不能要求每个响应都长一个样。
     */
    private Map<String, Object> unwrapCode(String action, Map<String, Object> body) {
        Object code = body.get("code");
        if (code instanceof Number number && number.intValue() != CODE_OK) {
            String message = AiJson.text(body, "message");
            if (message.isBlank()) {
                message = AiJson.text(body, "detail");
            }
            throw new BizException(502, action + "被 AI 服务拒绝："
                    + (message.isBlank() ? "code=" + code : message));
        }
        return body;
    }

    /** 取异常链里最贴底的那条消息（Spring 会把真实原因包两三层）。 */
    private static String rootMessage(Throwable e) {
        Throwable cur = e;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        String msg = cur.getMessage();
        if (msg == null || msg.isBlank()) {
            msg = cur.getClass().getSimpleName();
        }
        return AiJson.truncate(msg, 300);
    }

    /**
     * 由扩展名推断请求用的 MIME。
     *
     * <p>不做成通用 MIME 库：AI 服务主要按文件名后缀/内容判定文件类型，
     * 给一个够用的映射即可；未知类型退回 {@code application/octet-stream}。
     */
    public static String contentTypeOf(String filename) {
        String ext = extensionOf(filename);
        return switch (ext) {
            case "pdf" -> "application/pdf";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "bmp" -> "image/bmp";
            case "txt", "log", "md", "csv" -> "text/plain; charset=utf-8";
            case "ofd" -> "application/ofd";
            default -> MediaType.APPLICATION_OCTET_STREAM_VALUE;
        };
    }

    static String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int i = filename.lastIndexOf('.');
        return i >= 0 && i < filename.length() - 1 ? filename.substring(i + 1).toLowerCase(Locale.ROOT) : "";
    }
}
