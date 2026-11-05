package com.pmgt.ai.common.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

/**
 * 服务配置，全部来自环境变量（见 application.yml 的默认值与 ai-backend/README.md）。
 *
 * <p>与 Python 版一致的设计：<b>所有键名显式列出</b>，不做隐式映射——排查"配置为什么没生效"时，
 * 能一眼看出服务认哪些键。四个能力（对话 / OCR / 向量化 / 重排）默认共用同一个网关与同一把 sk，
 * 只有需要分开指向时才单独配置。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "ai")
public class AiSettings {

    /** 工作目录：OCR 中间产物、文档库、向量缓存都在它下面（默认 ./work）。 */
    private Path workDir = Path.of("./work");

    private Gateway gateway = new Gateway();
    private Llm llm = new Llm();
    private Ocr ocr = new Ocr();
    private Vec vec = new Vec();
    private Retrieval retrieval = new Retrieval();
    private OpenSearch openSearch = new OpenSearch();
    private Limits limits = new Limits();
    private BizQuery bizQuery = new BizQuery();
    private Reindex reindex = new Reindex();
    private Gate gate = new Gate();
    private Pipeline pipeline = new Pipeline();
    private Clean clean = new Clean();
    private Chunk chunk = new Chunk();

    /** 平台网关（OCR / 对话 / 向量化 / 重排共用）。 */
    @Getter
    @Setter
    public static class Gateway {
        /** 到 /v1 为止，例如 http://10.254.208.35:8090/v1 */
        private String baseUrl = "http://10.254.208.35:8090/v1";
        /** 用户 sk（与对话、OCR、向量化共用同一把）。 */
        private String apiKey = "";
        private int timeoutSeconds = 300;
    }

    /** 千问对话模型（OpenAI 兼容）。 */
    @Getter
    @Setter
    public static class Llm {
        private String model = "Qwen3.8-27B-W8A8";
        /** 单次送给模型的最大字符数；超过则按页截断，并在提示词里明确告知模型"你没看到全部"。 */
        private int maxInputChars = 20000;
        /** 输出上限。给得较大：思维链会吃掉大量额度，设小了会出现 content 为空。 */
        private int maxTokens = 16384;
        /** 是否保留思维链。默认 false——实测开启后思考耗尽额度、最终答案反而是空的。 */
        private boolean enableThinking = false;
    }

    /** 平台 OCR（PaddleOCR-VL）。本地 RapidOCR 兜底已在 Python 版移除，Java 版不再引入。 */
    @Getter
    @Setter
    public static class Ocr {
        private String model = "PaddleOCR-VL-1.6-0.9B";
        private int timeoutSeconds = 600;
        /** 同时在飞的请求数（实测并发 12 得 2.45 页/秒，是串行的 4.5 倍）。 */
        private int concurrency = 12;
        /** 每个请求带几页（平台建议 ≤16）。 */
        private int batchPages = 8;
        /** 是否识别印章。默认 false：开启会让含章文档吞吐减半，且低 DPI 下会编造印章文字。 */
        private boolean seal = false;
        private int sealMinPixels = 400000;
        /** 发给平台的图：150 DPI JPEG（实测 120~300 DPI 结果一致，但体积差 17 倍）。 */
        private int platformDpi = 150;
        private String platformFormat = "jpeg";
        private int platformQuality = 85;
        /** 判定扫描件的阈值：平均每页字符数低于此值即视为扫描件。 */
        private int scannedCharThreshold = 50;
    }

    /** 向量化与重排（Qwen3-VL-Embedding / Reranker）。 */
    @Getter
    @Setter
    public static class Vec {
        private String embedModel = "Qwen3-VL-Embedding-8B";
        private String rerankModel = "Qwen3-VL-Reranker-8B";
        /** 输出维度；0 = 不传该参数（用平台默认 4096）。
         * 实测本平台部署不支持 MRL 降维：传 dimensions 会 HTTP 400。 */
        private int dimensions = 0;
    }

    /** 检索链路参数。 */
    @Getter
    @Setter
    public static class Retrieval {
        /**
         * 召回条数（<b>送进 Reranker 的候选数</b>）。
         *
         * <p>它的作用与耗时（P0-2/P0-7 要求写清，别只看名字）：
         * 每次检索的重排打分对数 = 向量榜 recall 条 + 关键词榜 recall/2 条（去重后），
         * 而一次问答实测会走 2 次检索 ⇒ <b>每次问答 ≈ 1.5 × recall 对</b>。
         * 平台重排实测吞吐约 24 对/s ⇒ recall=50 时 ≈75 对/次 ≈3.1s、每次问答 ≈6.3s，
         * 问答上限被压到 ≈0.16 QPS；recall 降到 20~25 可把上限提到 ≈0.4 QPS（约 2.5×）。
         * <b>但降召回会动到答案质量</b>，所以默认仍是 50（见 {@link #recallMode}）。
         */
        private int recall = 50;

        /** 精排后返回条数。 */
        private int topK = 5;

        /**
         * 召回档位（P0-7 的"便于后续降配"开关，<b>默认 baseline</b>）：
         * <ul>
         *   <li>{@code baseline} → 用 {@link #recall}（默认 50）；</li>
         *   <li>{@code low} → 用 {@link #recallLow}（默认 25），并记一条日志/指标说明"已降配"；</li>
         *   <li>{@code custom} → 仍用 {@link #recall}（运维自己填值，语义与 baseline 相同，
         *       只是让"我确实手填了"在配置里显式可见）。</li>
         * </ul>
         * ⚠️ <b>把默认值改成 low/25 之前必须先跑评测对比</b>：用 {@code eval/smoke-30.json}
         * 跑降配前后两轮，<b>引用命中率与数字一致率都不下降</b>才允许改默认
         * （口径见 {@code docs/AI模型调用与任务队列评估.md} §6.1 P0-2 与 §3.3）。
         */
        private String recallMode = "baseline";

        /** {@code recall-mode=low} 时使用的召回条数（P0-2 建议区间 20~25）。 */
        private int recallLow = 25;

        /** 索引后端：local（进程内余弦，零部署）| opensearch（正式选型）。 */
        private String backend = "local";

        /**
         * 检索候选来源（无状态化 B 项，2026-11-04）：
         * <ul>
         *   <li>{@code local}（<b>默认</b>）：候选从实例本地 {@code work/docs} 现算——
         *       与改造前逐字节一致，作为回退口径保留；</li>
         *   <li>{@code os}：候选直接从 OpenSearch（{@code pm-ai-chunks} 的 {@code _source}）按作用域拉取，
         *       任意副本检索结果一致、本地文档缓存清空不影响检索——<b>多副本的前提</b>；
         *       显式 {@code os} 但 {@code backend != opensearch} 时在检索前显式报错（不静默回退）；</li>
         *   <li>{@code auto}：跟随 {@code backend}（=opensearch 时即 {@code os}）。</li>
         * </ul>
         * 上线口径：生产 {@code .env} 设 {@code AI_RETRIEVAL_SOURCE=os}；出问题时改回
         * {@code local} 即回到改造前行为（本地副本与索引都还在，无需重建）。
         */
        private String source = "local";

        /**
         * OS 驱动候选的单次问答拉取上限（B 项的<b>候选上界</b>，服务端 {@code size} 语义）。
         *
         * <p>为什么必须显式给上界：关键词召回（2-gram + IDF）要对作用域内<b>全部</b>切片打分，
         * 改由 OS 拉取后如果作用域无限增长（全库几万切片），一次问答的拉取体积与时延都会失控。
         * 20000 ≈ 当前全库规模的两倍余量：正常提问取全作用域（与 local 口径等价），
         * 超大作用域时按排序截断并打 WARN（截断的是关键词那一路的候选池，向量召回不受影响）。
         */
        private int osCandidateLimit = 20000;
    }

    /**
     * OpenSearch 向量后端（P1-6 / 本轮接入）。
     *
     * <p>⚠️ <b>URL 必须指向"实际作为生产的那一台"</b>：本仓库文档里的 .110 与 .111 是
     * <b>两个彼此独立的单节点集群</b>（各自 {@code discovery.type: single-node}，数据集不共享），
     * <b>不要同时接业务</b>（否则同一个问题在两个后端上会给出不同召回，索引各自演化）。
     * 生产为 {@code http://10.254.212.110:9200}；{@code 10.254.212.111} 是冷备/演练机。
     */
    @Getter
    @Setter
    public static class OpenSearch {
        /** 生产集群地址；空值 = 未配置（{@code VEC_BACKEND=opensearch} 时会在检索前显式报错）。 */
        private String url = "http://10.254.212.110:9200";
        private String index = "pm-ai-chunks";
        /**
         * 解析产物索引（无状态化 A 项，2026-11-04）：{@code DocumentReader} 解析完成后
         * 把页文本与元信息写进这里（{@code _id = docId}），读路径（{@code read_page} /
         * 引用溯源 / reindex / 文档清单）本地缺失时从这里回源。
         * <b>没有向量字段</b>——它只负责"任意副本都能读到全文"，检索仍走 {@link #index}。
         */
        private String docsIndex = "pm-ai-docs";
        /** basic auth 用户名（生产是 admin；口令见 {@link #password}）。 */
        private String username = "admin";
        /**
         * 口令：<b>只从环境变量 / .env 读</b>（{@code OPENSEARCH_PASSWORD}）。
         * 绝不写进仓库、日志、异常消息与测试断言；{@code /health} 与 {@code configSummary()}
         * 只报"配没配"。
         */
        private String password = "";
        /** 单次请求超时（秒）。与模型超时分开：这是检索基础设施，不是 GPU 模型调用。 */
        private double timeoutSeconds = 20;
        /** {@code _bulk} 每批文档数（默认 500；切片向量 4096 维，单批约 10MB 级）。 */
        private int bulkSize = 500;
        /**
         * 是否启用 hybrid（BM25 + kNN 两路，再按 chunk_key 融合）。
         *
         * <p><b>默认关闭</b>，理由（不是懒得做）：① BM25 分与 {@code cosinesimil} 分<b>不同量纲</b>，
         * 加权求和必须先各自归一化，而本项目既有的融合口径是"向量命中优先、关键词补齐"，
         * 两套口径混用会让召回顺序不可解释；② 关键词那一路<b>本地已经有一份</b>
         * （{@code RetrievalService.keywordScores}，2-gram + IDF），开 hybrid 会出现"两套字面召回"；
         * ③ 开与不开的召回质量<b>没有评测基线</b>（{@code eval/smoke-30.json} 需先补页码标注），
         * 所以先留可配置开关、默认走纯 kNN，等有对比数据再决定。
         */
        private boolean hybrid = false;
    }

    /**
     * 模型调用的超时 / 并发 / 重试上限（P0-1、P0-5、P0-3，见
     * {@code docs/AI模型调用与任务队列评估.md} §4 与 §5.2.2）。
     *
     * <p>取值依据（都写在这里，避免"调参靠猜"）：
     * <ul>
     *   <li><b>超时</b>：{@code chat 150s}（硬约束 &lt; 调用方 180s，见
     *       {@link #callerTimeoutSeconds}）、{@code embed 30s}（单批 32 条，实测 P50 42ms/条，
     *       30s 已是 20 倍余量）、{@code rerank 20s}（75 对 ÷ 24 对/s ≈ 3.1s）、
     *       OCR 沿用 {@code ai.ocr.timeout-seconds=600}（单页 ~1.8s × 16 页 + 排队余量）；</li>
     *   <li><b>并发</b>：{@code chat 4}（对话平台 4 副本，每个同时只跑 1 条序列）、
     *       {@code ocr 12}（= 既有 {@code OCR_CONCURRENCY}，平台实测甜点在飞 12 → 2.45 页/s）、
     *       {@code embed 8}（手册实测"批 32 + 并发 8 = 147.9 条/s"，单卡饱和点，再大无收益）、
     *       {@code rerank 2}（单实例、峰值 24.8 对/s，且它是问答链路的单点）。</li>
     * </ul>
     */
    @Getter
    @Setter
    public static class Limits {
        /** 对话单轮超时（秒）。 */
        private double chatTimeoutSeconds = 150;
        /** 向量化单次请求超时（秒）。 */
        private double embedTimeoutSeconds = 30;
        /** 重排单次请求超时（秒）。 */
        private double rerankTimeoutSeconds = 20;

        /**
         * 调用方（主系统 → AI，{@code AI_CHAT_TIMEOUT}）的预算（秒）= 硬约束上界。
         *
         * <p>不变式：<b>所有 AI 侧模型超时都必须小于它</b>，否则"用户已超时、槽位仍被占用"
         * （P0-1 的根因）。启动时校验并把结论打进日志（见 {@code StartupDiagnostics}）。
         */
        private double callerTimeoutSeconds = 180;

        /** 同时在飞的对话请求上限（平台 4 副本）。 */
        private int chatConcurrency = 4;
        /** 同时在飞的向量化请求上限（手册：批 32 + 并发 8 = 147.9 条/s）。 */
        private int embedConcurrency = 8;
        /** 同时在飞的重排请求上限（单实例，问答链路单点，保守取 2）。 */
        private int rerankConcurrency = 2;

        /**
         * 交互式调用等 permit 的时长（毫秒）：超时即"模型繁忙"快速失败（503），
         * 而不是无限排队到用户超时。
         */
        private long interactiveAcquireMs = 1500;
        /** 批量调用（解析/重建索引）等 permit 的时长：没人等，可以排队。 */
        private long batchAcquireMs = 60000;

        /** 幂等调用的额外重试次数（OCR / embedding / 检索；<b>chat 永不重试</b>）。 */
        private int retryMax = 2;
        /** 首次退避（毫秒），此后按倍数增长（1s → 4s）。 */
        private long retryBackoffMs = 1000;
        /** 退避倍数。 */
        private double retryBackoffMultiplier = 4.0;
        /** 退避抖动上限（毫秒），避免多路重试同时打上去。 */
        private long retryJitterMs = 250;
    }

    /**
     * P2 受控查询（{@code docs/AI前端与集成方案.md} §11）的配置。
     *
     * <p>⚠️ 这里<b>只有超时</b>：回调地址与 {@code scope_token} 由主系统在每次 {@code /chat}
     * 请求里现给（{@code biz_query}），AI 侧不配置、也不持有任何长期凭据——
     * 这正是 §11.1"反向回调"的意思（AI 服务不直连库，地址由主系统告诉它）。
     */
    @Getter
    @Setter
    public static class BizQuery {
        /**
         * 回调主系统 {@code /api/ai/query/{entity}} 的超时（秒）。
         *
         * <p>为什么是 20s（15~30s 区间内）：主系统侧是"一条受控 SQL + 写 operate_log"，
         * 正常亚秒级，这个量级足够吸收并发与偶发慢查询；同时它远小于网关的 300s——
         * 回调要是卡死，宁可这一轮问答明说"系统数据没查到"，也不能把整轮问答拖成几分钟
         * （工具调用是问答链路里的一环，它慢，用户就一起等）。
         */
        private int timeoutSeconds = 20;

        /**
         * 回调主系统时是否放过证书校验（<b>默认 true</b>，MS2 / 2026-11-05）。
         *
         * <p>为什么必须是 true：主系统入口 {@code https://app.lhim.com:8180} 用的是
         * <b>自签证书</b>（issuer = subject = {@code CN=lhim.com}，<b>没有 SAN</b>）。
         * 两条独立的失败路径，缺一不可：
         * <ol>
         *   <li>自签 ⇒ 默认 truststore 直接 {@code PKIX path building failed}；</li>
         *   <li>{@code CN=lhim.com ≠ app.lhim.com} 且无 SAN ⇒ 就算把证书导进信任库，
         *       hostname 校验仍然失败。</li>
         * </ol>
         * 所以中期要么换一张带 {@code SAN=DNS:app.lhim.com} 的证书，要么把 {@code CN}
         * 改成能匹配的名字；在那之前只能 trust-all，并靠<b>内网可达</b>兜住风险。
         *
         * <p>这与 OBS 客户端"忽略证书校验"是同一套风险口径；开关只作用于本客户端，
         * 不影响 LLM / OCR 的出口。
         */
        private boolean insecureTls = true;
    }

    /**
     * MS2：重建索引的<b>跨实例单写者锁</b>。
     *
     * <p>为什么需要：改造前 {@code ReindexService} 的并发保护是<b>进程内 {@code jobs} Map</b>，
     * 双副本时两台各自判"没人跑"，于是同一次 force reindex 会被并行执行两遍——
     * 索引被反复清空重建，检索在重建期间返回空结果。
     *
     * <p>为什么用 OpenSearch 而不是建表：建 {@code ai_reindex_job} 表要求 AI 侧连主库，
     * 破坏"AI 不碰主库、只认主系统 HTTP 契约"的边界；OS 本来就是两端共享的存储，
     * {@code op_type=create} 又是天然的原子抢占，零新增依赖。
     */
    @Getter
    @Setter
    public static class Reindex {
        /** 锁索引名（默认 {@code pm-ai-locks}）；复用 {@code ai.open-search} 的连接配置。 */
        private String lockIndex = "pm-ai-locks";

        /**
         * 锁过期秒数（默认 3600）。
         *
         * <p>进程被 {@code kill -9} 时锁不会被删，靠它自愈——<b>不需要人工删锁</b>。
         * 取值要大于"一次全量重建的最长耗时"，否则重建还没结束锁就到期被别人抢走。
         */
        private int lockTtlSeconds = 3600;
    }

    /**
     * L1 <b>业务并发闸门</b>（{@code PipelineGate}）的配置（设计 §5，P1-β）。
     *
     * <p>与 {@link Limits}（L2 每模型信号量）的分工是<b>两层、单向</b>：
     * L1 决定"哪个任务可以开始干活"（准入、排队、公平、背压），
     * L2 决定"一次模型调用能不能打到平台"（4/12/8/2 的公平信号量）。
     * <b>先 L1 后 L2，且 L1 的 permit 全程持有</b>（硬规则 H1）——顺序反了就是经典死锁。
     *
     * <p>取值的依据一律写在各字段上；**默认值刻意与既有行为对齐**（PARSE 4 = 既有
     * {@code uploadTaskExecutor} 的 maxPoolSize 4、队列 100 = 既有队列容量），
     * 这样"接入 L1"不改变今天已经跑通的行为，只把"谁先跑"变得可控、可观测。
     */
    @Getter
    @Setter
    public static class Gate {
        /** 是否启用 L1 闸门。false = 完全退回接入前的行为（仅用于灰度对照/排障）。 */
        private boolean enabled = true;

        /** 交互式（{@code /chat}、自检、检索调试）通道。 */
        private Interactive interactive = new Interactive();
        /** 批量上传解析（{@code BATCH.PARSE}）通道。 */
        private BatchParse batchParse = new BatchParse();
        /** 重建索引（{@code BATCH.REINDEX}）通道。 */
        private BatchReindex batchReindex = new BatchReindex();
        /** 批量向量化（{@code BATCH.EMBED}）通道。 */
        private BatchEmbed batchEmbed = new BatchEmbed();
        /** 评测跑批（{@code BATCH.EVAL}）通道。 */
        private BatchEval batchEval = new BatchEval();

        /** 按项目公平调度（设计 §5.3）：每个项目在飞上限的兜底值（各通道可覆盖）。 */
        private int perProjectInflightMax = 4;

        /**
         * 软闸门（设计 §5.2 唯一需要"抢占"语义的地方）：**交互式队列非空时暂停派发新的
         * {@code BATCH.PARSE}**。它只影响"新任务能不能开始"，**绝不踢掉正在跑的批量任务**。
         */
        private boolean pauseBatchWhenInteractive = true;

        /**
         * 运行时调整（设计 §5.6 白名单）：只支持**优先级权重 / 老化参数 / 软闸门开关**三项。
         * 准入上限与队列上限<b>不支持热更新</b>（要重启），理由见设计 §5.6（改了要重跑验收指标）。
         * 这里放的是"运行时可改字段"的初值。
         */
        private Priority priority = new Priority();

        /** 优先级权重与老化参数（{@code effective_priority} 的三个组成项，见设计 §5.2）。 */
        @Getter
        @Setter
        public static class Priority {
            private int interactiveWeight = 100;
            private int batchParseWeight = 20;
            private int batchReindexWeight = 10;
            private int batchEmbedWeight = 5;
            private int batchEvalWeight = 0;

            /** 老化：每等满 {@link #agingStepSeconds} 秒加 {@link #agingBonusPerStep} 分（防饥饿）。 */
            private int agingStepSeconds = 30;
            private int agingBonusPerStep = 2;
            /** 老化补偿上限（避免"等得久"直接压过交互式）。 */
            private int agingBonusMax = 40;
        }

        /** 交互式通道：**不排队**（队列 0），等不到 permit 就是 503 快速失败。 */
        @Getter
        @Setter
        public static class Interactive {
            /**
             * 在飞上限。<b>默认 = {@code LLM_CHAT_CONCURRENCY}（4）</b>：交互式的瓶颈是平台 4 个
             * 对话副本，L1 若给更大的值，多出来的请求只是在 L2 排队，指标会误导（设计 §5.10.2 第 6 条）。
             */
            private int max = 4;
            /**
             * 队列上限（个）。<b>默认 0</b>，理由：交互式的纪律是"要么 1.5s 内开始、要么 503"，
             * 一个"能进但等不到"的队列只会制造"看起来接受了、其实永远在等"的假象（诚实失败的反面）。
             */
            private int queue = 0;
            /**
             * 等待时长（毫秒）。默认沿用 {@code MODEL_ACQUIRE_TIMEOUT_MS}（1500），
             * 即 {@code /chat} 的"1.5s 快速失败"语义。
             */
            private long waitMs = 1500;
        }

        /** 批量上传解析通道（现状：线程池 max 4 + 队列 100 —— 这两个默认值与它逐字对齐）。 */
        @Getter
        @Setter
        public static class BatchParse {
            private int max = 4;
            private int queue = 100;
            private long waitMs = 0;
            /** 每项目在飞上限（{@code ceil(max/2)} = 2 起，这里默认 4 = 设计 §5.3 的建议值）。 */
            private int perProjectMax = 4;
        }

        /** 重建索引通道：**串行**（现状 {@code ReindexService} 单 job，这里只是把该语义显式化）。 */
        @Getter
        @Setter
        public static class BatchReindex {
            private int max = 1;
            private int queue = 2;
            private long waitMs = 1500;
            private int perProjectMax = 1;
        }

        /**
         * 批量向量化通道。默认 4（不是 L2 的 8）——理由是**向量化是批内并行**：
         * 每个文档的向量化在 L2 内部已经把 embed 信号量打满（批 32 × 并发 8），
         * L1 再放 8 个文档进来只会让它们在 L2 排队（设计 §5.10.2 第 6 条"不允许 L1 上限 > L2 之和"）。
         */
        @Getter
        @Setter
        public static class BatchEmbed {
            private int max = 4;
            private int queue = 100;
            private long waitMs = 60000;
            private int perProjectMax = 4;
        }

        /** 评测跑批通道：最低优先级、并发 1（设计 §5.2）。 */
        @Getter
        @Setter
        public static class BatchEval {
            private int max = 1;
            private int queue = 100;
            private long waitMs = 60000;
            private int perProjectMax = 1;
        }
    }

    /**
     * 流水线阶段上报（设计 §4，P0-β 的 AI 侧）配置。
     *
     * <p>AI 服务不直连库：阶段/产物/事件一律<b>回调主系统</b>
     * （{@code POST /api/ai/pipeline/**}，鉴权头 {@code X-AI-Service-Token}）。
     * 契约（snake_case，兼容 camelCase，真实 HTTP 状态码，响应体 {@code {code,message,data}}）冻结在
     * 设计文档 §4.4.3；两侧必须逐字一致。
     *
     * <p><b>令牌只从环境变量 / .env 读</b>（{@code AI_SERVICE_TOKEN}）：
     * 绝不写进仓库、日志、异常消息、指标与测试断言——与 {@code OPENSEARCH_PASSWORD} 同一条纪律。
     */
    @Getter
    @Setter
    public static class Pipeline {
        /**
         * 主系统基地址，例如 {@code http://10.254.208.36:8180}（8180 = 宿主机发布口 `WEB_PORT`；
         * 容器内部的 pm-backend 仍是 8080，不要填那个，AI 容器直连 backend:8080 通常不通）。
         * （AI 服务是**回调方**，所以这里配主系统的地址，与 {@code gateway.base-url} 不是一回事）。
         */
        private String baseUrl = "";
        /** 阶段上报开关。默认 false：没配 token/地址时不做任何外呼，行为与接入前一致。 */
        private boolean enabled = false;
        /** 上报令牌（{@code X-AI-SERVICE-Token}）。只从环境变量/.env 读。 */
        private String serviceToken = "";
        /** 单次上报的超时（秒）。上报是 best-effort，**不能拖慢主流程**，故取小值。 */
        private double timeoutSeconds = 3;
        /**
         * 阶段上报失败的重试次数。默认 0：非终态上报**不重试**（失败只 WARN + 计数，
         * 设计 §4.4.3 "上报失败不得影响主流程"）。
         */
        private int maxRetries = 0;
        /** 首次退避（毫秒），仅用于**终态**上报（终态丢失会让任务永远停在 RUNNING）。 */
        private long retryBackoffMs = 200;
        /**
         * 终态（{@code /finish}）上报的额外重试次数。默认 2（共 3 次尝试），
         * 设计明确要求"终态上报失败要重试"——终态以主系统为准，丢了就是脏状态。
         */
        private int finishRetries = 2;
        /** 心跳续约间隔（秒），设计 §5.9 定的是 30s。 */
        private int heartbeatSeconds = 30;
        /** 领取租约时长（秒）。 */
        private int leaseSeconds = 90;
        /** 是否把 {@code run_id} 写进日志 MDC（便于按任务排障）。 */
        private boolean mdc = true;

        /**
         * 切片键形态（设计 §3.3.3 的三层防护 L1）。
         *
         * <ul>
         *   <li>{@code legacy}（<b>默认</b>）：{@code docId:pageNo:sha1(文本)[0:12]}，三段；
         *       与接入前逐字节一致 ⇒ <b>升级不使既有索引与向量缓存失效</b>；</li>
         *   <li>{@code rev}：{@code d=<docId>:p=<pageNo>:h=<sha1>:c=<cleanRev>:k=<chunkRev>}，五段。
         *       清洗/切片规则版本变化 ⇒ 切片键变化 ⇒ 旧索引不会被误当命中。切换后需跑一次
         *       {@code POST /admin/reindex} 把索引与缓存改写为新键。</li>
         * </ul>
         *
         * <p>两种形态的解析器都在 {@code PipelineRev.parseChunkKey}（兼容读），所以切换期间
         * 新旧键可以共存而不报错。
         */
        private String chunkKeyFormat = "legacy";

        /** 解析版本（{@code parse_rev}）：改进解析逻辑（渲染/OCR 路由）时 +1。 */
        private int parseRev = 1;
        /**
         * 清洗版本（{@code clean_rev}）：<b>0 = 清洗关闭（与接入前逐字一致）</b>；
         * 启用清洗后从 1 起步，<b>规则清单 / 每条规则开关 / 阈值任一变化即 +1</b>
         * （设计 §3.3.2 的 CleanRev 口径）。它同时进切片键（L1）、向量缓存校验（L2）与
         * {@code /admin/reindex} 的重建判据（L3）。
         */
        private int cleanRev = 2;   // 代码契约：清洗规则有变更时必须与 CleanRules.ALL 一起发版递增
        /** 切片版本（{@code chunk_rev}）：切分参数或算法变化时 +1。 */
        private int chunkRev = 0;
    }

    /**
     * 清洗阶段（设计 §3.3，G1/T7）的配置。
     *
     * <p><b>默认关闭</b>：{@code ai.clean.enabled=false} ⇒ {@code CLEAN} 阶段如实上报
     * {@code SKIPPED} 并把解析后的原始文本直接交给切分，<b>行为与接入前逐字一致</b>
     * （{@code clean_rev=0}）。要吃到清洗收益就显式打开，并把 {@code clean_rev} +1
     * （规则清单/开关/阈值任一变化都要 +1，否则"规则改了但缓存不失效"）。
     *
     * <p>规则只作用于<b>文本层</b>与<b>平台 OCR markdown</b> 两路解析结果——清洗函数是<b>纯函数</b>
     * （同输入 + 同 {@code clean_rev} ⇒ 同输出），因此可以缓存、可以复算、可以做前后对照。
     */
    @Getter
    @Setter
    public static class Clean {
        /**
         * 清洗总开关。默认 <b>false</b>：
         * <ul>
         *   <li>{@code false} ⇒ CLEAN 阶段报 {@code SKIPPED}（带原因），切片输入 = 解析原文；</li>
         *   <li>{@code true}  ⇒ CLEAN 阶段报 {@code DONE}/{@code PARTIAL}（带 counters），
         *       并按下面的规则清单逐条清洗；</li>
         * </ul>
         * 打开时请同时把 {@code ai.pipeline.clean-rev} 设为 ≥1 并跑一次
         * {@code POST /admin/reindex?force=true}（旧切片键与旧向量缓存都会失效）。
         */
        private boolean enabled = false;

        /**
         * 启用的规则清单（逗号分隔）。**默认空**——空表示按每条规则自身的 {@code defaultEnabled()} 启用（新增规则自动生效，无需改配置）；显式列出时只开列出的——
         * 即 §3.3.2 的 C1~C7；<b>C8（水印）默认关</b>（合规风险高于收益，见文档 §3.3.2），
         * 要用就显式写成 {@code c1,...,c8} 并配置 {@link #watermarkPatterns}。
         *
         * <p>清单里出现未知规则 id 时启动期只 WARN（不静默当成"开"），规则清单本身进
         * {@code clean_rev} 的口径（改了清单就要 +1）。
         */
        private String rules = "";

        /**
         * C1 的跨页重复阈值：同一归一化行在 <b>≥ 该比例</b> 的页出现，且位于页首/页末 2 行内 ⇒ 判为页眉/页脚。
         * 默认 0.5（设计 §3.3.2 的判据）。
         */
        private double headerFooterRatio = 0.5;

        /** C1 的最小行长（字符）：短于此的行不参与页眉/页脚判定（设计给的兜底是"< 4 字不参与"）。 */
        private int headerFooterMinChars = 4;

        /**
         * C6 段级去重的处置方式：默认 {@code false} = <b>只标记不删</b>
         * （{@code duplicate_of} 进产物，供人工复核）；{@code true} 才真的删掉重复段。
         */
        private boolean dedupDrop = false;

        /**
         * C8 水印剔除的正则白名单（逗号分隔）。为空 = 该规则不生效（默认空）。
         * <b>只删命中白名单的行</b>，且被删的行一律进 {@code removed_lines}。
         */
        private String watermarkPatterns = "";
    }

    /**
     * 切分阶段（设计 §3.4，G11/G12）的配置。
     *
     * <p>与 {@link Clean} 的关系：清洗先跑（纯函数），切分吃清洗后的文本。
     * 两者都进切片键（{@code clean_rev/chunk_rev}），所以任何参数变化都必须 +1 对应版本。
     */
    @Getter
    @Setter
    public static class Chunk {
        /**
         * 是否启用改进切分（结构感知 + 表格整块 + 重叠 + 父子块）。
         *
         * <p>默认 <b>false</b>（保守默认，`code-1.6` 起）：{@code false} 即
         * <b>接入前的切法</b>（段落累积到 {@code chunk-chars} 就断、无重叠、无结构感知、
         * 无长度上限），所以上线本身不改变任何既有文档的切片/索引口径。
         *
         * <p>开启条件（缺一不可）：① {@code eval/smoke-30.json} 的 {@code citation_pages}
         * 已人工标注；② 已有 recall@5 基线；③ 改 {@code true} 后跑一次
         * {@code POST /admin/reindex?force=true}——否则新切法只作用于之后的文档，
         * 新旧切片混在同一套索引里，recall 数字不可比。
         */
        private boolean improved = false;

        /** 单个切片的<b>目标</b>字数（打包目标，不是硬上限）。默认 500，与接入前一致。 */
        private int chunkChars = 500;

        /**
         * 单个切片的<b>硬上限</b>（字符）。验收口径：不存在 &gt; 该值的切片。
         *
         * <p>为什么是 2000（4 × chunk-chars）：切片是检索单元，太长会让向量语义被稀释；
         * 2000 字 ≈ 一页 A4 正文，仍能整页回答"某页说了什么"。超长段落按句末标点二次切。
         */
        private int maxCharLen = 2000;

        /**
         * 相邻切片的重叠比例（0~1）。默认 0.12（设计 §3.4.3 给的区间 10%~15% 的中点附近）。
         *
         * <p>重叠<b>按句回退</b>（向前找最近的句末标点，最多回退 {@code 0.15 × chunk-chars}），
         * 且<b>只发生在同一页内</b>（不跨页，保持页码语义）。表格片不参与重叠。
         */
        private double overlapRatio = 0.12;

        /** 是否按标题/条款边界优先切（设计 §3.4.1）；关闭即退化为"按段落打包"。 */
        private boolean structureAware = true;

        /** 表格整块不截断（设计 §3.4.2）；关闭则表格与正文一样参与打包。 */
        private boolean tablesWhole = true;

        /** 父块摘要的字数上限（设计 §3.4.4 的 {@code parentSummary} ≤ 300 字，这里默认 200）。 */
        private int parentSummaryChars = 200;
    }
}
