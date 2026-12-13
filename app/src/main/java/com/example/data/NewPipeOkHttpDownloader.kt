package com.example.data

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * NewPipeExtractor, medya akışları (ExoPlayer / indirme) ve yedek API sorguları için OkHttp istemcileri sağlar.
 */
object AuraHttpClientProvider {
    private const val TAG = "AuraHttpClientProvider"

    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    const val YOUTUBE_REFERER = "https://www.youtube.com/"

    /**
     * NewPipe DownloaderImpl tarafından kullanılan temel OkHttpClient.
     */
    val newPipeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(IPv4FirstDns())
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * ExoPlayer OkHttpDataSource ve medya indirme için User-Agent + Referer başlıklarını ekleyen ve loglayan istemci.
     */
    val mediaStreamClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(IPv4FirstDns())
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val host = original.url.host.lowercase()
                val builder = original.newBuilder()
                if (original.header("User-Agent") == null) {
                    builder.header("User-Agent", USER_AGENT)
                }
                if ((host.contains("youtube.com") || host.contains("googlevideo.com")) &&
                    original.header("Referer") == null
                ) {
                    builder.header("Referer", YOUTUBE_REFERER)
                }
                val finalRequest = builder.build()
                Log.d(
                    TAG,
                    "OkHttp Media Headers [${finalRequest.method} ${finalRequest.url.host}]: ${finalRequest.headers}"
                )
                chain.proceed(finalRequest)
            }
            .build()
    }

    /**
     * İstemci yeniden denemesi ve yedek API sorguları için kısa zaman aşımlı OkHttpClient.
     */
    val fallbackApiClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(IPv4FirstDns())
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Piped/Invidious örneklerini ve erişilebilirliği hızlıca yoklamak için kısa zaman aşımlı istemci.
     */
    val fastProxyProbeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(IPv4FirstDns())
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val host = original.url.host.lowercase()
                val builder = original.newBuilder()
                if (original.header("User-Agent") == null) {
                    builder.header("User-Agent", USER_AGENT)
                }
                if ((host.contains("youtube.com") || host.contains("googlevideo.com")) &&
                    original.header("Referer") == null
                ) {
                    builder.header("Referer", YOUTUBE_REFERER)
                }
                chain.proceed(builder.build())
            }
            .build()
    }
}

/**
     * IPv4 adreslerini önceliklendiren DNS çözümleyici.
     */
class IPv4FirstDns : okhttp3.Dns {
    override fun lookup(hostname: String): List<java.net.InetAddress> {
        val addresses = okhttp3.Dns.SYSTEM.lookup(hostname)
        return addresses.sortedBy { if (it is java.net.Inet4Address) 0 else 1 }
    }
}

/**
 * NewPipe uygulamasının resmi DownloaderImpl mimarisiyle uyumlu OkHttp tabanlı Downloader sınıfı.
 */
class DownloaderImpl private constructor(
    private val client: OkHttpClient
) : Downloader() {

    companion object {
        private const val TAG = "DownloaderImpl"
        const val USER_AGENT = AuraHttpClientProvider.USER_AGENT
        private const val YOUTUBE_DOMAIN = "youtube.com"
        private const val YOUTUBE_CONSENT_COOKIE = "SOCS=CAI; PREF=f2=8000000"

        @Volatile
        private var instance: DownloaderImpl? = null

        /**
         * DownloaderImpl tekil örneğini OkHttpClient ile başlatır ve döner.
         */
        fun init(client: OkHttpClient = AuraHttpClientProvider.newPipeClient): DownloaderImpl {
            return instance ?: synchronized(this) {
                instance ?: DownloaderImpl(client).also { instance = it }
            }
        }

        /**
         * Başlatılmış DownloaderImpl örneğini döner.
         */
        fun getInstance(): DownloaderImpl {
            return instance ?: init()
        }
    }

    /**
     * NewPipeExtractor isteklerini User-Agent, Referer ve YouTube çerez başlıklarıyla yürütür ve başlıkları loglar.
     */
    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val requestBody: RequestBody? = when {
            dataToSend != null && dataToSend.isNotEmpty() -> dataToSend.toRequestBody(null)
            httpMethod.equals("POST", ignoreCase = true) -> ByteArray(0).toRequestBody(null)
            else -> null
        }

        val okRequestBuilder = okhttp3.Request.Builder()
            .url(url)
            .method(httpMethod, requestBody)
            .header("User-Agent", USER_AGENT)

        headers.forEach { (headerName, headerValueList) ->
            okRequestBuilder.removeHeader(headerName)
            if (headerValueList.size > 1) {
                headerValueList.forEach { value ->
                    okRequestBuilder.addHeader(headerName, value)
                }
            } else if (headerValueList.size == 1) {
                okRequestBuilder.header(headerName, headerValueList[0])
            }
        }

        if (url.contains(YOUTUBE_DOMAIN, ignoreCase = true) || url.contains("googlevideo.com", ignoreCase = true)) {
            if (!headers.containsKey("Referer")) {
                okRequestBuilder.header("Referer", AuraHttpClientProvider.YOUTUBE_REFERER)
            }
            if (url.contains(YOUTUBE_DOMAIN, ignoreCase = true) && !headers.containsKey("Cookie")) {
                okRequestBuilder.header("Cookie", YOUTUBE_CONSENT_COOKIE)
            }
        }

        val finalRequest = okRequestBuilder.build()
        Log.d(
            TAG,
            "NewPipe OkHttp Headers [${finalRequest.method} ${finalRequest.url.host}]: ${finalRequest.headers}"
        )

        client.newCall(finalRequest).execute().use { response ->
            if (response.code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested", url)
            }

            val responseBodyToReturn = response.body?.bytes()?.let { bytes ->
                String(bytes, StandardCharsets.UTF_8)
            }.orEmpty()

            val latestUrl = response.request.url.toString()
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                responseBodyToReturn,
                latestUrl
            )
        }
    }
}
