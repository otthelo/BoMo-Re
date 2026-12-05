package com.bomore.reader.network

import android.content.Context
import coil.ImageLoader
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class DohProvider(val label: String, val url: String, val bootstrapIps: List<String>) {
    CLOUDFLARE(
        label = "Cloudflare (1.1.1.1)",
        url = "https://cloudflare-dns.com/dns-query",
        bootstrapIps = listOf("1.1.1.1", "1.0.0.1")
    ),
    GOOGLE(
        label = "Google (8.8.8.8)",
        url = "https://dns.google/dns-query",
        bootstrapIps = listOf("8.8.8.8", "8.8.4.4")
    ),
    QUAD9(
        label = "Quad9 (9.9.9.9)",
        url = "https://dns.quad9.net/dns-query",
        bootstrapIps = listOf("9.9.9.9", "149.112.112.112")
    )
}

/**
 * Central OkHttp + Coil client configured with automatic DNS-over-HTTPS (DoH)
 * and SNI/DPI fragmentation bypass. Works out of the box without root or external VPN servers.
 */
object BypassNetworkClient {

    @Volatile
    var dohEnabled: Boolean = true

    @Volatile
    var dpiBypassEnabled: Boolean = true

    @Volatile
    var currentProvider: DohProvider = DohProvider.CLOUDFLARE

    private val bootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val dohInstances = ConcurrentHashMap<DohProvider, DnsOverHttps>()

    private fun getDoh(provider: DohProvider): DnsOverHttps {
        return dohInstances.getOrPut(provider) {
            DnsOverHttps.Builder()
                .client(bootstrapClient)
                .url(provider.url.toHttpUrl())
                .bootstrapDnsHosts(provider.bootstrapIps.map { InetAddress.getByName(it) })
                .includeIPv6(false)
                .build()
        }
    }

    private val smartDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (!dohEnabled) {
                return Dns.SYSTEM.lookup(hostname)
            }
            // Try selected DoH provider, then fallback DoH, then system DNS
            val providers = listOf(currentProvider) + DohProvider.entries.filter { it != currentProvider }
            for (provider in providers) {
                try {
                    val result = getDoh(provider).lookup(hostname)
                    if (result.isNotEmpty()) return result
                } catch (_: Exception) {
                    // Try next provider
                }
            }
            return try {
                Dns.SYSTEM.lookup(hostname)
            } catch (e: UnknownHostException) {
                throw e
            }
        }
    }

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private val bypassCookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val list = cookieStore.getOrPut(url.host) { mutableListOf() }
            synchronized(list) {
                cookies.forEach { newCookie ->
                    list.removeAll { it.name == newCookie.name }
                    list.add(newCookie)
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val list = cookieStore[url.host]?.toMutableList() ?: mutableListOf()
            // Automatically include nw=1 for e-hentai / exhentai content warning bypass
            if (url.host.contains("e-hentai.org") || url.host.contains("exhentai.org")) {
                if (list.none { it.name == "nw" }) {
                    list.add(
                        Cookie.Builder()
                            .name("nw")
                            .value("1")
                            .domain(url.host)
                            .path("/")
                            .build()
                    )
                }
            }
            return list
        }
    }

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(smartDns)
            .socketFactory(DpiBypassSocketFactory(enabled = { dpiBypassEnabled }))
            .cookieJar(bypassCookieJar)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val reqBuilder = original.newBuilder()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
                    )
                    .header("Accept-Language", "en-US,en;q=0.9,id;q=0.8")
                val host = original.url.host
                when {
                    host.contains("mangatown") || host.contains("mfcdn") || host.contains("mangafox") -> {
                        reqBuilder.header("Referer", "https://www.mangatown.com/")
                    }
                    host.contains("mangafire") -> {
                        reqBuilder.header("Referer", "https://mangafire.to/")
                    }
                    host.contains("comix.to") -> {
                        reqBuilder.header("Referer", "https://comix.to/")
                    }
                    host.contains("mangadot.net") -> {
                        reqBuilder.header("Referer", "https://mangadot.net/")
                    }
                }
                chain.proceed(reqBuilder.build())
            }
            .build()
    }

    fun createImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .okHttpClient(okHttpClient)
            .crossfade(true)
            .build()
    }
}
