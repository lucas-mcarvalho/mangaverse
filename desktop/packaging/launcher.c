/*
 * MangaVerse.exe: carrega o Java que vem junto (runtime\) dentro deste mesmo processo e chama o main() do app.
 * Assim a janela, a barra de tarefas e o Gerenciador de Tarefas mostram "MangaVerse", e não "javaw".
 */
#include <windows.h>
#include <shobjidl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "jni.h"

typedef jint(JNICALL *CreateJavaVM)(JavaVM **, void **, void *);

/* placas de vídeo híbridas: usa a dedicada, como fazem os leitores e players */
__declspec(dllexport) DWORD NvOptimusEnablement = 1;
__declspec(dllexport) int AmdPowerXpressRequestHighPerformance = 1;

static int fail(const wchar_t *text) {
    MessageBoxW(NULL, text, L"MangaVerse", MB_ICONERROR | MB_OK);
    return 1;
}

/* app\classpath.txt tem um .jar por linha, na ordem certa -> "-Djava.class.path=app\a.jar;app\b.jar" */
static char *classpath(void) {
    FILE *f = fopen("app\\classpath.txt", "rb");
    if (!f) return NULL;
    size_t cap = 1 << 16, len = 0;
    char *out = malloc(cap), line[1024];
    len += sprintf(out, "-Djava.class.path=");
    while (fgets(line, sizeof line, f)) {
        line[strcspn(line, "\r\n")] = 0;
        if (!line[0]) continue;
        if (len + strlen(line) + 8 > cap) out = realloc(out, cap *= 2);
        len += sprintf(out + len, "app\\%s;", line);
    }
    out[len - 1] = 0; /* sem o último ";", que incluiria a pasta atual */
    fclose(f);
    return out;
}

int WINAPI wWinMain(HINSTANCE self, HINSTANCE prev, PWSTR args, int show) {
    wchar_t dir[32768];
    GetModuleFileNameW(NULL, dir, 32768);
    *wcsrchr(dir, L'\\') = 0;
    /* tudo é achado a partir da pasta do app, por caminhos relativos: nomes de usuário com acento não atrapalham */
    if (!SetCurrentDirectoryW(dir)) return fail(L"Não foi possível abrir a pasta do MangaVerse.");
    SetCurrentProcessExplicitAppUserModelID(L"MangaVerse.Desktop");

    wchar_t dll[32768];
    _snwprintf(dll, 32768, L"%ls\\runtime\\bin", dir);
    SetDllDirectoryW(dll);
    HMODULE jvm = LoadLibraryW(L"runtime\\bin\\server\\jvm.dll");
    CreateJavaVM create = jvm ? (CreateJavaVM)(void *)GetProcAddress(jvm, "JNI_CreateJavaVM") : NULL;
    char *cp = classpath();
    if (!create || !cp) return fail(L"Faltam arquivos do MangaVerse. Instale de novo.");

    JavaVMOption o[] = {
        {cp, NULL},
        {"-Xmx1536m", NULL},
        {"-Xss2m", NULL},
        /* devolve memória ao Windows quando o app está parado */
        {"-XX:G1PeriodicGCInterval=60000", NULL},
        /* na primeira vez guarda as classes já lidas; as próximas aberturas ficam mais rápidas */
        {"-XX:+AutoCreateSharedArchive", NULL},
        {"-XX:SharedArchiveFile=app\\mangaverse.jsa", NULL},
        {"-Xlog:cds=off", NULL},
        {"-Xlog:cds+dynamic=off", NULL},
        {"--enable-native-access=ALL-UNNAMED", NULL},
        /* sem isto as coroutines veem as classes do Android e procuram a thread principal dele, não a do Swing */
        {"-Dkotlinx.coroutines.fast.service.loader=false", NULL},
        {"-Dcompose.application.configure.swing.globals=true", NULL},
    };
    JavaVMInitArgs a = {JNI_VERSION_21, sizeof o / sizeof o[0], o, JNI_FALSE};
    JavaVM *vm;
    JNIEnv *env;
    if (create(&vm, (void **)&env, &a) != JNI_OK) return fail(L"O MangaVerse não conseguiu iniciar. Feche outros programas e tente de novo.");

    jclass main = (*env)->FindClass(env, "com/mangaverse/desktop/MainKt");
    jmethodID m = main ? (*env)->GetStaticMethodID(env, main, "main", "([Ljava/lang/String;)V") : NULL;
    if (!m) {
        (*env)->ExceptionDescribe(env); /* aparece ao abrir com a saída de erro redirecionada */
        return fail(L"O MangaVerse não abriu: arquivos faltando ou com defeito. Instale de novo.");
    }
    (*env)->CallStaticVoidMethod(env, main, m, (*env)->NewObjectArray(env, 0, (*env)->FindClass(env, "java/lang/String"), NULL));
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        return fail(L"O MangaVerse encontrou um erro e fechou. Veja o arquivo mangaverse.log na pasta de dados do app.");
    }
    (*vm)->DestroyJavaVM(vm);
    return 0;
}
