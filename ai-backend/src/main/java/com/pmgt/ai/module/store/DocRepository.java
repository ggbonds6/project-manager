package com.pmgt.ai.module.store;

import com.pmgt.ai.common.config.AiSettings;
import com.pmgt.ai.module.retrieval.DocMeta;
import com.pmgt.ai.module.retrieval.DocMetaStore;
import com.pmgt.ai.module.retrieval.OpenSearchIndex;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 文档库统一入口（无状态化 A 项，2026-11-04）：本地 {@link DocStore} + OS 产物索引
 * （{@code pm-ai-docs}）的读写编排。
 *
 * <h2>为什么需要这一层</h2>
 * <p>多副本改造的判定标准是「任意副本都能完成检索、引用回读、清单查看——本地 {@code work/}
 * 清空不影响任何功能」。单靠本地 {@code DocStore} 达不到：B 副本没有 A 副本解析的文档。
 * 所以所有<b>读</b>路径（{@code read_page} / 引用溯源 / reindex / 文档清单）都改为
 * 「本地优先（快），OS 回源（兜底）」；所有<b>写</b>路径在解析入库/元数据回填后把产物
 * 同步写进 OS（本地副本保留，作为缓存与排错现场）。
 *
 * <h2>失败纪律</h2>
 * <ul>
 *   <li><b>写 OS 失败不阻断解析</b>（best-effort + WARN）：解析要花几分钟 OCR，不能因为
 *       最后一步写 OS 失败就作废整份工作；本地副本还在，{@code /admin/reindex} 会补写。</li>
 *   <li><b>读 OS 失败不冒充"文档不存在"</b>：WARN 留痕后按 null 返回，上层给出"找不到文档"
 *       的明确答复——宁可让用户看到可操作的失败，也不静默吞掉。</li>
 * </ul>
 */
@Slf4j
@Service
public class DocRepository {

    private final DocStore docStore;
    private final OpenSearchIndex openSearchIndex;
    private final DocMetaStore docMetaStore;
    private final AiSettings settings;

    public DocRepository(DocStore docStore, OpenSearchIndex openSearchIndex,
                         DocMetaStore docMetaStore, AiSettings settings) {
        this.docStore = docStore;
        this.openSearchIndex = openSearchIndex;
        this.docMetaStore = docMetaStore;
        this.settings = settings;
    }

    /** OS 产物索引是否可用（配了集群地址才启用读写；本地-only 部署完全走 DocStore）。 */
    public boolean osDocsAvailable() {
        return openSearchIndex.configured();
    }

    /** OS 产物索引文档数（自检/对账用）。 */
    public long osDocsCount() {
        return openSearchIndex.docsCount();
    }

    /**
     * 单文档：<b>本地优先，OS 回源</b>。两处都没有返回 {@code null}（调用方按"找不到"答复）。
     *
     * <p>为什么不反过来"OS 优先"：两份数据在写入时同源（见 {@link #persistToOs}），
     * 本地读是文件系统的一次 read，OS 回源是一次 HTTP——热路径（read_page 在问答循环里
     * 会被反复调用）没必要每次都过网络。
     */
    public StoredDoc get(String docId) {
        if (docId == null || docId.isBlank()) {
            return null;
        }
        StoredDoc local = docStore.get(docId);
        if (local != null) {
            return local;
        }
        if (!osDocsAvailable()) {
            return null;
        }
        try {
            return openSearchIndex.getStoredDoc(docId);
        } catch (RuntimeException e) {
            log.warn("OS 产物回源失败（docId={}）：{}", docId, e.getMessage());
            return null;
        }
    }

    /**
     * 把一份解析产物写进 OS（解析入库 / 元数据回填 / reindex 补写共用）。
     * <b>best-effort</b>：失败只 WARN，不抛——见类注释的失败纪律。
     */
    public void persistToOs(StoredDoc doc) {
        if (doc == null || !osDocsAvailable()) {
            return;
        }
        try {
            openSearchIndex.putStoredDoc(doc, docMetaStore.get(doc.getDocId()));
            log.info("解析产物已写入 OS（docId={}，pages={}）：任意副本可回源", doc.getDocId(), doc.pageCount());
        } catch (RuntimeException e) {
            log.warn("解析产物写入 OS 失败（docId={}，本地副本保留，可由 /admin/reindex 补写）：{}",
                    doc.getDocId(), e.getMessage());
        }
    }

    /**
     * 全库元信息清单（{@code StoredDoc.meta()} 同形状）：OS 优先（多副本一致），
     * 未配置或失败时回落本地 {@link DocStore#list()}（回落是 WARN 而不是静默——排错要能看见）。
     */
    public List<Map<String, Object>> listMetas() {
        if (osDocsAvailable()) {
            try {
                return openSearchIndex.listStoredDocMetas(10000);
            } catch (RuntimeException e) {
                log.warn("OS 文档清单查询失败，回落本地 DocStore：{}", e.getMessage());
            }
        }
        return docStore.list();
    }

    /** reindex 的文档枚举：OS 优先（M2），未配置/失败回落本地，升序。 */
    public List<String> listDocIds() {
        if (osDocsAvailable()) {
            try {
                return openSearchIndex.listStoredDocIds(10000);
            } catch (RuntimeException e) {
                log.warn("OS 文档枚举失败，回落本地 DocStore：{}", e.getMessage());
            }
        }
        List<String> ids = new ArrayList<>();
        for (StoredDoc doc : docStore.allDocs()) {
            ids.add(doc.getDocId());
        }
        Collections.sort(ids);
        return ids;
    }

    /** 删除 OS 产物（删除级联的第二步；调用方已按 best-effort 包 try/catch）。 */
    public void deleteFromOs(String docId) {
        if (!osDocsAvailable()) {
            return;
        }
        openSearchIndex.deleteStoredDoc(docId);
    }

    /**
     * 删除该文档在切片索引里的全部切片，返回删掉的条数（删除级联的<b>第一步</b>）。
     *
     * <p>为什么切片必须单独删、而且必须先删：{@code pm-ai-docs}（产物）与
     * {@code pm-ai-chunks}（检索单元）是两个索引，只清前者会留下"检索得到、却回源不到"的
     * 孤儿切片——它们照样进候选池，生成的引用在主系统里映射不到附件。
     */
    public int deleteChunks(String docId) {
        if (!osDocsAvailable()) {
            return 0;
        }
        return openSearchIndex.deleteDoc(docId);
    }

    /** 该文档在切片索引里的切片数（判"文档是否还存在"时与产物索引一并算）。 */
    public long countChunks(String docId) {
        if (!osDocsAvailable()) {
            return 0;
        }
        return openSearchIndex.countChunks(docId);
    }
}
