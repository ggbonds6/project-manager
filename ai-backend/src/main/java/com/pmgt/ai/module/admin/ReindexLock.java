package com.pmgt.ai.module.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pmgt.ai.common.config.AiSettings;
import com.pmgt.ai.module.retrieval.OpenSearchIndex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.net.InetAddress;

/**
 * 重建索引的跨实例单写者锁（MS2）。
 *
 * <p>问题：{@code ReindexService} 原来的并发保护是<b>进程内 {@code jobs} Map</b>，
 * 双副本时两台各自判"没人跑" → 同一次 force reindex 并行跑两遍，
 * 索引被反复清空重建，重建期间检索一直返回空。
 *
 * <p>做法：OpenSearch 文档当锁，{@code PUT ...?op_type=create} 是<b>原子</b>的
 * （已存在直接 409），两台同时抢只有一台拿到 201。锁自带 {@code expires_at}，
 * 进程被 {@code kill -9} 时靠 TTL 自愈，<b>不需要人工删锁</b>。
 *
 * <p>为什么不建 {@code ai_reindex_job} 表：那要求 AI 侧连主库，破坏
 * "AI 不碰主库、只认主系统 HTTP 契约"这条边界；OS 本来就是两端共享的存储。
 *
 * <p>为什么 local 后端不加锁：{@code local} 是进程内向量，天然只有一个实例，
 * 进程内的 {@code jobs} 检查已经够用；此时 {@link #enabled()} 返回 false，行为与改造前一致。
 */
@Component
public class ReindexLock {

    private static final Logger log = LoggerFactory.getLogger(ReindexLock.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** 锁文档 id：全局只有一个重建任务，固定 id 即可。 */
    private static final String LOCK_ID = "reindex";

    private final AiSettings settings;
    private final OpenSearchIndex index;
    /** 持有者标识（主机名/pid）：锁文档里记下来，便于事后核对"是谁占的"。 */
    private final String owner = localOwner();

    public ReindexLock(AiSettings settings, OpenSearchIndex index) {
        this.settings = settings;
        this.index = index;
    }

    /** 是否需要跨实例锁（OS 后端才需要；local 后端单实例，进程内检查已够）。 */
    public boolean enabled() {
        return index.configured();
    }

    /**
     * 抢锁。
     *
     * @return true = 抢到（或本就不需要锁）；false = 已被别的实例持有
     * @throws com.pmgt.ai.module.retrieval.VecClient.VecException 集群不可达等硬错误
     */
    public boolean tryAcquire() {
        if (!enabled()) {
            return true;
        }
        String indexName = settings.getReindex().getLockIndex();
        // 先看有没有过期锁：TTL 自愈的落点（kill -9 之后没人删锁，只能靠这里清）
        try {
            String existing = index.getDocOrNull(indexName, LOCK_ID);
            if (existing != null && expired(existing)) {
                log.warn("检测到过期的重建锁（{}），清理后重新抢占", existing);
                index.deleteDocQuietly(indexName, LOCK_ID);
            }
        } catch (RuntimeException e) {
            // 读不到锁文档就当"没有锁"，让 createOnce 去裁决（它才是原子判据）
            log.warn("读取重建锁失败，直接尝试抢占：{}", e.getMessage());
        }

        long now = System.currentTimeMillis();
        long expiresAt = now + Math.max(60, settings.getReindex().getLockTtlSeconds()) * 1000L;
        String body = "{\"owner\":\"" + owner + "\",\"started_at\":" + now
                + ",\"expires_at\":" + expiresAt + "}";
        boolean acquired = index.createOnce(indexName, LOCK_ID, body);
        if (acquired) {
            log.info("重建锁已获取（owner={}，TTL={}s）", owner, settings.getReindex().getLockTtlSeconds());
        }
        return acquired;
    }

    /** 释放锁（完成/取消/失败都要调；删失败只记 WARN，TTL 会兜底）。 */
    public void release() {
        if (!enabled()) {
            return;
        }
        index.deleteDocQuietly(settings.getReindex().getLockIndex(), LOCK_ID);
    }

    private static boolean expired(String docJson) {
        try {
            JsonNode root = MAPPER.readTree(docJson);
            JsonNode source = root.path("_source").path("expires_at");
            if (source.isMissingNode()) {
                return true;
            }
            return source.asLong(0) <= System.currentTimeMillis();
        } catch (Exception e) {
            // 解析不了就当作已过期：宁可多重抢一次（有原子判据兜底），也别永远卡在死锁上
            return true;
        }
    }

    private static String localOwner() {
        String host = "unknown";
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {
            // 内网 DNS 不通只影响可读性
        }
        String runtime = ManagementFactory.getRuntimeMXBean().getName();
        String id = host + "/" + (runtime == null ? "0" : runtime);
        return id.length() <= 120 ? id : id.substring(0, 120);
    }
}
