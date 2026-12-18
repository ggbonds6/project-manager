package com.pmgt.module.ai.client;

import com.pmgt.module.ai.config.AiProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 实例注册表（MS2）：负载均衡的核心逻辑，值得有独立用例。
 *
 * <p>这些断言对应方案 §8.8 的验收第 13/14 条（负载分布、实例摘除）——
 * 真机上要靠两台机器才能验，这里有单测就能在发版前挡住"LB 永远压一台"这类退化。
 */
class AiInstanceRegistryTest {

    private static AiProperties props(String urls) {
        AiProperties p = new AiProperties();
        p.setBaseUrl("http://a:8100");
        p.setBaseUrls(urls);
        p.setInstanceDownSeconds(30);
        return p;
    }

    @Test
    void 单实例时永远只选那一台且不算多实例() {
        AiInstanceRegistry registry = new AiInstanceRegistry(props(""));
        assertTrue(registry.single());
        assertEquals("http://a:8100", registry.acquire());
        registry.release("http://a:8100");
        assertEquals("http://a:8100", registry.acquire());
    }

    @Test
    void 选在飞最少的实例() {
        AiInstanceRegistry registry = new AiInstanceRegistry(
                props("http://a:8100,http://b:8100"));
        assertFalse(registry.single());
        // 第一次两台都空闲 → 取配置顺序第一台
        String first = registry.acquire();
        assertEquals("http://a:8100", first);
        // a 上压着 1 个，b 空闲 → 下一次必须选 b
        assertEquals("http://b:8100", registry.acquire());
        registry.release("http://a:8100");
        registry.release("http://b:8100");
    }

    @Test
    void 失败摘除后不再被选中() {
        AiInstanceRegistry registry = new AiInstanceRegistry(
                props("http://a:8100,http://b:8100"));
        registry.markDown("http://a:8100");
        assertTrue(registry.isDown("http://a:8100"));
        assertEquals("http://b:8100", registry.acquire());
        assertFalse(registry.aliveOthers("http://b:8100"), "只剩 b 可用时不该再换台重试");
        registry.release("http://b:8100");
    }

    @Test
    void 全部摘除时回退到一台而不是直接失败() {
        AiInstanceRegistry registry = new AiInstanceRegistry(
                props("http://a:8100,http://b:8100"));
        registry.markDown("http://a:8100");
        registry.markDown("http://b:8100");
        // 宁可试一次也别直接失败：回退失败会再摘除一次，代价很小；
        // 而直接失败会让"两台同时抖一下"变成整站不可用。
        String picked = registry.acquire();
        assertTrue(picked.equals("http://a:8100") || picked.equals("http://b:8100"));
        registry.release(picked);
    }

    @Test
    void 顺序调用时两台轮流承接而不是全压第一台() {
        AiInstanceRegistry registry = new AiInstanceRegistry(
                props("http://a:8100,http://b:8100"));
        // 真机事故：least-loaded 在"两台都空闲"时按列表顺序取，顺序 20 次实测 22:0 全压一台。
        // in-flight 只在"有请求正在飞"时才有区分度，而本系统低并发是常态（人工点几次），
        // 所以平手必须有裁决，否则第二台等于备机、§8.8 第 13 条的分布要求永远不达标。
        int a = 0;
        int b = 0;
        for (int i = 0; i < 6; i++) {
            String url = registry.acquire();
            registry.release(url); // 逐个归还：每次进来时两台 in-flight 都是 0（纯平手场景）
            if ("http://a:8100".equals(url)) {
                a++;
            } else if ("http://b:8100".equals(url)) {
                b++;
            }
        }
        assertEquals(3, a, "顺序调用应有一半落在 a");
        assertEquals(3, b, "顺序调用应有一半落在 b（修复前这里是 6:0）");
    }

    @Test
    void 名额成对释放后inFlight归零() {
        AiInstanceRegistry registry = new AiInstanceRegistry(props("http://a:8100"));
        String url = registry.acquire();
        registry.release(url);
        registry.release(url); // 多释放一次也不该变成负数（in-flight 虚低会让 LB 永远偏这一台）
        Integer inFlight = (Integer) registry.snapshot().get(0).get("in_flight");
        assertEquals(0, inFlight);
    }
}
