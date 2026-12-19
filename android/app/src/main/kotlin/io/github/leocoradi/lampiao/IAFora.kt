package io.github.leocoradi.lampiao

import lampiao.nucleo.Mcp
import lampiao.nucleo.Zim
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

/**
 * IA de fora: liga o servidor MCP (núcleo, Mcp.kt) na rede Wi-Fi para uma IA de outro aparelho consultar
 * a biblioteca e os locais do mapa. Fica ligado enquanto o app estiver aberto ou até desligar na tela.
 */
object IAFora {
    const val PORTA = 8765
    private var servidor: AutoCloseable? = null

    private val mcp = Mcp(object : Mcp.Acervo {
        override fun livros(): Map<String, Zim> = Lampiao.livrosAbertos()
        override fun locais(): JSONObject? = runCatching {
            JSONObject(File(File(Lampiao.base(), "mapas"), "locais.json").readText())
        }.getOrNull()
    })

    /** Código de acesso: 24 letras aleatórias, guardado no aparelho; "trocar" gera outro (o antigo para de valer). */
    private fun codigo(trocar: Boolean = false): String {
        val f = File(Lampiao.pastaEstado(), "codigo-mcp")
        if (!trocar) f.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.length >= 24 }?.let { return it }
        val letras = "abcdefghijkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        val novo = (1..24).map { letras[r.nextInt(letras.length)] }.joinToString("")
        Lampiao.gravar(f, novo)
        return novo
    }

    @Synchronized
    fun ligar() {
        if (servidor == null) servidor = mcp.servir(PORTA, codigo())
    }

    @Synchronized
    fun desligar() {
        servidor?.close()
        servidor = null
    }

    @Synchronized
    fun trocarCodigo() {
        val ligado = servidor != null
        desligar()
        codigo(trocar = true)
        if (ligado) ligar()
    }

    /** Endereços IPv4 da rede local (Wi-Fi ou roteador do próprio celular). */
    private fun enderecos(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }
            .map { it.hostAddress ?: "" }.filter { it.isNotEmpty() }.distinct()
    }.getOrDefault(emptyList())

    @Synchronized
    fun estado(): JSONObject = JSONObject()
        .put("ligado", servidor != null)
        .put("porta", PORTA)
        .put("enderecos", JSONArray(enderecos()))
        .put("codigo", codigo())
}
