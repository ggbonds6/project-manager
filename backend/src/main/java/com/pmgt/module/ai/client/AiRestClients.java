package com.pmgt.module.ai.client;

import com.pmgt.module.ai.config.AiHttpClientConfig;
import com.pmgt.module.ai.config.AiProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 按实例预建的 RestClient 集合（MS2）。
 *
 * <p>为什么不在请求时改 baseUrl：{@code RestClient} 的基址是构造期绑定的，
 * 用绝对 URI 覆盖 baseUrl 依赖 {@code UriBuilderFactory} 的细节行为——那种"能用但没把握"
 * 的写法在发版夜里最容易出事。实例数是配置里固定的个位数，预建几张表最省心。
 *
 * <p>每个实例建两套（问答长超时 / 其它短超时），与单实例时那两个 Bean 的语义一致；
 * 单实例部署时本类只建一套，且与 {@code AiHttpClientConfig} 里的默认 Bean 指向同一地址。
 */
@Component
public class AiRestClients {

    private final Map<String, RestClient> chats;
    private final Map<String, RestClient> fasts;

    /**
     * 生产构造。
     *
     * <p>⚠️ <b>必须显式 {@code @Autowired}</b>：本类还有一个"直接注入 client"的测试用构造，
     * 两个构造都是 public 时 Spring 6 无法选择，启动会报
     * {@code No default constructor found}（实测在 87 上踩到，容器 unhealthy）。
     */
    @org.springframework.beans.factory.annotation.Autowired
    public AiRestClients(AiProperties props, RestClient.Builder builder) {
        Map<String, RestClient> chatMap = new LinkedHashMap<>();
        Map<String, RestClient> fastMap = new LinkedHashMap<>();
        Duration chatTimeout = Duration.ofSeconds(Math.max(1, props.getChatTimeoutSeconds()));
        Duration fastTimeout = Duration.ofSeconds(Math.max(1, props.getTimeoutSeconds()));
        for (String url : props.effectiveBaseUrls()) {
            chatMap.put(url, AiHttpClientConfig.build(props, builder, chatTimeout, url));
            fastMap.put(url, AiHttpClientConfig.build(props, builder, fastTimeout, url));
        }
        this.chats = Map.copyOf(chatMap);
        this.fasts = Map.copyOf(fastMap);
    }

    /** 取某实例的问答客户端（长超时）；未知实例回落到默认 Bean 的等价配置。 */
    public RestClient chat(String baseUrl) {
        RestClient client = chats.get(baseUrl);
        if (client == null) {
            throw new IllegalStateException("未知的 AI 实例地址：" + baseUrl);
        }
        return client;
    }

    /** 取某实例的快速客户端（短超时）。 */
    public RestClient fast(String baseUrl) {
        RestClient client = fasts.get(baseUrl);
        if (client == null) {
            throw new IllegalStateException("未知的 AI 实例地址：" + baseUrl);
        }
        return client;
    }

    /**
     * 测试专用：直接注入"已经建好"的 client。
     *
     * <p>为什么需要它：{@code MockRestServiceServer.bindTo(builder)} 是把拦截器装进
     * <b>requestFactory</b>，而上面的生产构造会用 {@code AiHttpClientConfig.build} 按超时
     * <b>重建</b> requestFactory —— 那会把 mock 覆盖掉，于是测试真的去连 {@code ai.test}
     * 然后报"连接失败"（看起来像业务 bug，其实是测试装错了，历史上踩过一次）。
     */
    AiRestClients(Map<String, RestClient> chats, Map<String, RestClient> fasts) {
        this.chats = Map.copyOf(chats);
        this.fasts = Map.copyOf(fasts);
    }
}
