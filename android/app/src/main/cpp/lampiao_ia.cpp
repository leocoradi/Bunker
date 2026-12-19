// Ponte JNI entre o app e o llama.cpp: carrega o modelo GGUF e gera a resposta em pedaços.
// Um modelo por vez; o lado Kotlin (IALocal.kt) garante uma pergunta por vez.
#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <string>
#include <vector>
#include "llama.h"
#include "ggml-backend.h"

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "LampiaoIA", __VA_ARGS__)

namespace {

struct Modelo {
    llama_model *modelo = nullptr;
    llama_context *ctx = nullptr;
};

std::string texto(JNIEnv *env, jstring s) {
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string r(c);
    env->ReleaseStringUTFChars(s, c);
    return r;
}

// Tamanho do prefixo de bytes que fecha caracteres UTF-8 inteiros (um token pode cortar um acento no meio).
size_t utf8Completo(const std::string &s) {
    size_t i = s.size();
    size_t volta = 0;
    while (i > 0 && volta < 4) {
        unsigned char c = s[i - 1];
        if ((c & 0xC0) != 0x80) { // início de caractere
            size_t precisa = c < 0x80 ? 1 : (c >> 5) == 0x6 ? 2 : (c >> 4) == 0xE ? 3 : (c >> 3) == 0x1E ? 4 : 1;
            return (volta + 1 >= precisa) ? s.size() : i - 1;
        }
        --i;
        ++volta;
    }
    return s.size();
}

} // namespace

extern "C" JNIEXPORT void JNICALL
Java_io_github_leocoradi_lampiao_IALocal_iniciar(JNIEnv *env, jclass, jstring pastaLibs) {
    ggml_backend_load_all_from_path(texto(env, pastaLibs).c_str());
    llama_backend_init();
}

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_leocoradi_lampiao_IALocal_carregar(JNIEnv *env, jclass, jstring caminho, jint nCtx, jint threads) {
    auto mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model *modelo = llama_model_load_from_file(texto(env, caminho).c_str(), mp);
    if (!modelo) return 0;
    auto cp = llama_context_default_params();
    cp.n_ctx = nCtx;
    cp.n_batch = 512;
    cp.n_threads = threads;
    cp.n_threads_batch = threads;
    llama_context *ctx = llama_init_from_model(modelo, cp);
    if (!ctx) { llama_model_free(modelo); return 0; }
    auto *m = new Modelo{modelo, ctx};
    return reinterpret_cast<jlong>(m);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_leocoradi_lampiao_IALocal_liberar(JNIEnv *, jclass, jlong h) {
    auto *m = reinterpret_cast<Modelo *>(h);
    if (!m) return;
    llama_free(m->ctx);
    llama_model_free(m->modelo);
    delete m;
}

// Gera a resposta para a conversa (papéis e textos alternados). A cada pedaço chama saida.pedaco(byte[]);
// se ele devolver false, para. Devolve null se deu certo, ou a mensagem de erro.
extern "C" JNIEXPORT jstring JNICALL
Java_io_github_leocoradi_lampiao_IALocal_responder(JNIEnv *env, jclass, jlong h, jobjectArray papeis, jobjectArray textos,
                                              jint maxTokens, jobject saida) {
    auto *m = reinterpret_cast<Modelo *>(h);
    if (!m) return env->NewStringUTF("Modelo não carregado.");
    const llama_vocab *vocab = llama_model_get_vocab(m->modelo);

    // Monta o texto da conversa com o modelo de chat do próprio GGUF.
    jsize n = env->GetArrayLength(papeis);
    std::vector<std::string> ps(n), ts(n);
    std::vector<llama_chat_message> msgs(n);
    for (jsize i = 0; i < n; i++) {
        ps[i] = texto(env, (jstring) env->GetObjectArrayElement(papeis, i));
        ts[i] = texto(env, (jstring) env->GetObjectArrayElement(textos, i));
    }
    for (jsize i = 0; i < n; i++) msgs[i] = {ps[i].c_str(), ts[i].c_str()};
    const char *tmpl = llama_model_chat_template(m->modelo, nullptr);
    std::vector<char> buf(16384);
    int32_t t = llama_chat_apply_template(tmpl, msgs.data(), n, true, buf.data(), (int32_t) buf.size());
    if (t > (int32_t) buf.size()) {
        buf.resize(t);
        t = llama_chat_apply_template(tmpl, msgs.data(), n, true, buf.data(), (int32_t) buf.size());
    }
    if (t < 0) return env->NewStringUTF("O modelo não tem um formato de conversa conhecido.");
    std::string prompt(buf.data(), t);
    // Modelos Qwen3/3.5: sem a etapa de "pensar", que gasta o tempo de um celular sem melhorar respostas curtas.
    if (tmpl && std::string(tmpl).find("<think>") != std::string::npos) prompt += "<think>\n\n</think>\n\n";

    int32_t nTok = -llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    std::vector<llama_token> toks(nTok);
    if (llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), toks.data(), nTok, true, true) < 0)
        return env->NewStringUTF("Não consegui ler a pergunta.");
    const int32_t nCtx = (int32_t) llama_n_ctx(m->ctx);
    if (nTok + maxTokens > nCtx) return env->NewStringUTF("A conversa ficou longa demais. Comece uma nova.");

    llama_memory_clear(llama_get_memory(m->ctx), true);
    const int32_t lote = (int32_t) llama_n_batch(m->ctx);
    for (int32_t i = 0; i < nTok; i += lote) {
        int32_t k = std::min(lote, nTok - i);
        if (llama_decode(m->ctx, llama_batch_get_one(toks.data() + i, k)) != 0)
            return env->NewStringUTF("Falha ao processar a pergunta.");
    }

    auto sp = llama_sampler_chain_default_params();
    llama_sampler *s = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(s, llama_sampler_init_top_k(20));
    llama_sampler_chain_add(s, llama_sampler_init_top_p(0.8f, 1));
    llama_sampler_chain_add(s, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(s, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    jclass cls = env->GetObjectClass(saida);
    jmethodID pedaco = env->GetMethodID(cls, "pedaco", "([B)Z");
    std::string pendente;
    char peca[256];
    const char *erro = nullptr;
    auto enviar = [&](bool tudo) -> bool {
        size_t k = tudo ? pendente.size() : utf8Completo(pendente);
        if (k == 0) return true;
        jbyteArray b = env->NewByteArray((jsize) k);
        env->SetByteArrayRegion(b, 0, (jsize) k, reinterpret_cast<const jbyte *>(pendente.data()));
        jboolean segue = env->CallBooleanMethod(saida, pedaco, b);
        env->DeleteLocalRef(b);
        pendente.erase(0, k);
        return segue && !env->ExceptionCheck();
    };
    for (int32_t i = 0; i < maxTokens; i++) {
        llama_token tok = llama_sampler_sample(s, m->ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;
        int32_t np = llama_token_to_piece(vocab, tok, peca, sizeof(peca), 0, false);
        if (np > 0) pendente.append(peca, np);
        if (!enviar(false)) break;
        if (llama_decode(m->ctx, llama_batch_get_one(&tok, 1)) != 0) { erro = "Falha ao gerar a resposta."; break; }
    }
    if (!env->ExceptionCheck()) enviar(true);
    llama_sampler_free(s);
    return erro ? env->NewStringUTF(erro) : nullptr;
}
