package com.pmgt.ai.common.config;

import com.pmgt.ai.module.retrieval.DocMeta;
import com.pmgt.ai.module.retrieval.DocMetaStore;
import com.pmgt.ai.module.retrieval.OpenSearchIndex;
import com.pmgt.ai.module.store.DocStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Collection;
import java.util.Map;

/**
 * 少量需要显式装配的 Bean。
 *
 * <p>为什么单独放这里：`DocStore` 是"以根目录为参数"的普通类（便于单测塞临时目录），
 * 不适合自己声明成 `@Component`（那样就得靠 `@Value` 拿目录、单测更难写）。
 * 由配置类按 `ai.work-dir` 装配一次，测试里也能直接 `new DocStore(tempDir)`。
 */
@Configuration
public class BeansConfig {

    @Bean
    public DocStore docStore(AiSettings settings) {
        return DocStore.underWorkDir(settings.getWorkDir());
    }

    /**
     * 文档过滤元数据：本地 {@code work/doc-meta.json} 作为<b>读缓存</b>，
     * 真相取 OS 产物索引（多副本一致，见 {@link DocMetaStore#withRemote}）。
     */
    @Bean
    public DocMetaStore docMetaStore(AiSettings settings, OpenSearchIndex openSearchIndex) {
        return new DocMetaStore(settings.getWorkDir())
                .withRemote(new DocMetaStore.RemoteMetaSource() {
                    @Override
                    public DocMeta get(String docId) {
                        return openSearchIndex.configured() ? openSearchIndex.getStoredDocMeta(docId) : null;
                    }

                    @Override
                    public Map<String, DocMeta> getAll(Collection<String> docIds) {
                        return openSearchIndex.configured()
                                ? openSearchIndex.storedDocMetas(docIds) : Map.of();
                    }
                });
    }
}
