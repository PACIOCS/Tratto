package dev.paciocs.tratto

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Modello aperto scaricato sul tablet (Gemma 4 o Qwen3) eseguito con LiteRT-LM: niente rete, nulla esce dal dispositivo.
 * Il motore resta caricato tra una richiesta e l'altra (caricarlo richiede qualche secondo) e si libera con [release].
 * Da chiamare solo da thread di lavoro.
 */
object LocalLlm {
    private var engine: Engine? = null
    private var enginePath: String? = null
    private var engineVision = false
    @Volatile private var busy = false

    fun interface TextListener { fun onText(soFar: String) }

    /** Il motore nativo c'è su questo processore? (solo arm64) */
    @JvmStatic
    fun supported(): Boolean = try {
        android.os.Build.SUPPORTED_64_BIT_ABIS.any { it == "arm64-v8a" }
    } catch (t: Throwable) { false }

    @JvmStatic
    @Synchronized
    fun release() {
        if (busy) return
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
        enginePath = null
    }

    private fun engineFor(path: String, cacheDir: String, vision: Boolean, maxTokens: Int): Engine {
        val cur = engine
        if (cur != null && path == enginePath && (engineVision || !vision)) return cur
        try { cur?.close() } catch (_: Throwable) { }
        engine = null
        // prima la GPU (molto più veloce); se il dispositivo non la regge, il processore
        var last: Throwable? = null
        for (gpu in listOf(true, false)) {
            try {
                val e = Engine(EngineConfig(
                    modelPath = path,
                    backend = if (gpu) Backend.GPU() else Backend.CPU(),
                    visionBackend = if (vision) Backend.CPU() else null,
                    maxNumTokens = maxTokens,
                    maxNumImages = if (vision) 4 else null,
                    cacheDir = cacheDir,
                ))
                e.initialize()
                engine = e
                enginePath = path
                engineVision = vision
                return e
            } catch (t: Throwable) {
                last = t
            }
        }
        throw java.io.IOException("Impossibile avviare il modello sul dispositivo: " + (last?.message ?: "errore sconosciuto"), last)
    }

    private fun textOf(m: Message): String =
        m.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }

    /**
     * Una risposta. history = turni precedenti come coppie {ruolo "user"/"model", testo}; images = JPEG/PNG.
     * listener riceve il testo accumulato; se cancel diventa vero si ferma e restituisce ciò che c'è.
     */
    @JvmStatic
    @Synchronized
    @Throws(java.io.IOException::class)
    fun generate(
        path: String, cacheDir: String, vision: Boolean, maxTokens: Int,
        system: String?, history: List<Array<String>>, prompt: String, images: List<ByteArray>,
        cancel: AtomicBoolean?, listener: TextListener?,
    ): String {
        busy = true
        try {
            val useVision = vision && images.isNotEmpty()
            val e = engineFor(path, cacheDir, useVision, maxTokens)
            val initial = history.map { if (it[0] == "model") Message.model(it[1]) else Message.user(it[1]) }
            val cfg = ConversationConfig(
                systemInstruction = system?.let { Contents.of(it) },
                initialMessages = initial,
                samplerConfig = SamplerConfig(40, 0.95, 0.6, 0),
            )
            e.createConversation(cfg).use { conv ->
                val parts = ArrayList<Content>()
                if (useVision) images.take(4).forEach { parts.add(Content.ImageBytes(it)) }
                parts.add(Content.Text(prompt))
                val sb = StringBuilder()
                val done = CountDownLatch(1)
                var err: Throwable? = null
                conv.sendMessageAsync(Contents.of(parts), object : MessageCallback {
                    override fun onMessage(message: Message) {
                        val t = textOf(message)
                        // alcune versioni mandano il testo accumulato, altre solo il pezzo nuovo
                        if (t.length >= sb.length && t.startsWith(sb)) { sb.setLength(0); sb.append(t) } else sb.append(t)
                        listener?.onText(clean(sb.toString()))
                        if (cancel?.get() == true) try { conv.cancelProcess() } catch (_: Throwable) { }
                    }
                    override fun onDone() { done.countDown() }
                    override fun onError(throwable: Throwable) { err = throwable; done.countDown() }
                })
                while (!done.await(200, TimeUnit.MILLISECONDS)) {
                    if (cancel?.get() == true) try { conv.cancelProcess() } catch (_: Throwable) { }
                }
                val ex = err
                if (ex != null && !(cancel?.get() == true)) throw java.io.IOException("Il modello sul dispositivo si è fermato: " + (ex.message ?: ""), ex)
                return clean(sb.toString())
            }
        } finally {
            busy = false
        }
    }

    /** Toglie il «ragionamento» che alcuni modelli scrivono prima della risposta. */
    @JvmStatic
    fun clean(s: String): String {
        var r = s
        val open = r.indexOf("<think>")
        if (open >= 0) {
            val close = r.indexOf("</think>", open)
            r = if (close >= 0) r.substring(0, open) + r.substring(close + 8) else r.substring(0, open)
        }
        return r.trimStart()
    }
}
