package com.fntv.app.api;

import okhttp3.OkHttpClient;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import java.security.cert.X509Certificate;
import javax.net.ssl.X509TrustManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.HostnameVerifier;

public class FnApiManager {
    private static FnApiManager instance;
    private FnApiService apiService;
    private final AuthInterceptor authInterceptor;
    private OkHttpClient okHttpClient; // 供 API 和图片使用
    private OkHttpClient streamClient; // 专供视频流使用（独立连接池）
    private static final HostnameVerifier TRUST_ALL_HOSTS = (hostname, session) -> true;

    private FnApiManager() {
        authInterceptor = new AuthInterceptor();
    }

    public static synchronized FnApiManager getInstance() {
        if (instance == null) instance = new FnApiManager();
        return instance;
    }

    private OkHttpClient buildClient(boolean streaming) {
        try {
            X509TrustManager trustAll = new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
                @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            };
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[]{trustAll}, new java.security.SecureRandom());

            OkHttpClient.Builder builder = new OkHttpClient.Builder()
                    .addInterceptor(authInterceptor)
                    .sslSocketFactory(sslContext.getSocketFactory(), trustAll)
                    .hostnameVerifier(TRUST_ALL_HOSTS);
            applyTimeouts(builder, streaming);
            return builder.build();
        } catch (Exception e) {
            OkHttpClient.Builder builder = new OkHttpClient.Builder().addInterceptor(authInterceptor)
                    .hostnameVerifier(TRUST_ALL_HOSTS);
            applyTimeouts(builder, streaming);
            try {
                X509TrustManager fallbackTrust = new X509TrustManager() {
                    @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
                    @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
                    @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                };
                SSLContext sc = SSLContext.getInstance("TLS");
                sc.init(null, new TrustManager[]{fallbackTrust}, new java.security.SecureRandom());
                builder.sslSocketFactory(sc.getSocketFactory(), fallbackTrust);
            } catch (Exception ignored) {}
            return builder.build();
        }
    }

    /**
     * 视频流按两次读之间的间隔计时。正常播放会持续收到数据，超时只打断已经停住的连接。
     * 待机后半开连接如果继续用 0 超时，播放会一直挂起。
     */
    private static void applyTimeouts(OkHttpClient.Builder builder, boolean streaming) {
        if (streaming) {
            builder.connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                    .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .connectionPool(new okhttp3.ConnectionPool(4, 30, java.util.concurrent.TimeUnit.SECONDS));
        } else {
            builder.connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                    .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .connectionPool(new okhttp3.ConnectionPool(2, 10, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    /** 丢掉空闲连接。正在读写的连接不受影响，下次请求会重新握手。 */
    public void evictIdleConnections() {
        evictPool(okHttpClient);
        evictPool(streamClient);
    }

    private static void evictPool(OkHttpClient client) {
        if (client == null) return;
        try {
            client.connectionPool().evictAll();
        } catch (Exception ignored) {}
    }

    public void updateBaseUrl(String baseUrl) {
        String effectiveBaseUrl = baseUrl;
        if (effectiveBaseUrl.endsWith("/")) {
            effectiveBaseUrl = effectiveBaseUrl.substring(0, effectiveBaseUrl.length() - 1);
        }
        int vIndex = effectiveBaseUrl.indexOf("/v");
        if (vIndex != -1) {
            effectiveBaseUrl = effectiveBaseUrl.substring(0, vIndex);
        }

        okhttp3.HttpUrl parsed = okhttp3.HttpUrl.parse(effectiveBaseUrl);
        authInterceptor.setNasHost(parsed == null ? "" : parsed.host());

        okHttpClient = buildClient(false);
        streamClient = buildClient(true);

        retrofit2.Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(effectiveBaseUrl + "/v/")
                .client(okHttpClient)
                .addConverterFactory(retrofit2.converter.gson.GsonConverterFactory.create())
                .build();
        apiService = retrofit.create(FnApiService.class);
    }

    public void setToken(String token) { authInterceptor.setToken(token); }
    public void setAccessCode(String code) { authInterceptor.setAccessCode(code); }
    public String getToken() { return authInterceptor.getToken(); }
    public void setReferer(String referer) { authInterceptor.setReferer(referer); }
    public FnApiService getApi() { return apiService; }

    /** 获取 OkHttpClient（API/图片） */
    public OkHttpClient getClient() { return okHttpClient; }

    /** 获取视频流专用 OkHttpClient（独立连接池） */
    public OkHttpClient getStreamClient() { return streamClient; }
}
