// Minimal JNI bridge that starts the bundled Node.js runtime (nodejs-mobile libnode.so, Node 22)
// in a background thread and forwards its stdout/stderr to logcat under the tag "FoliaNode".
//
// Adapted from nodejs-mobile's native-lib.cpp (MIT / Node.js license).
#include <jni.h>
#include <string>
#include <cstdlib>
#include <cstring>
#include <cstdio>
#include <pthread.h>
#include <unistd.h>
#include <android/log.h>

#include "node.h"

namespace {

const char* kTag = "FoliaNode";
int gStdoutPipe[2];
int gStderrPipe[2];
bool gRedirectStarted = false;

void* stdoutThread(void*) {
    char buf[2048];
    ssize_t n;
    while ((n = read(gStdoutPipe[0], buf, sizeof(buf) - 1)) > 0) {
        if (buf[n - 1] == '\n') --n;
        buf[n] = 0;
        __android_log_write(ANDROID_LOG_INFO, kTag, buf);
    }
    return nullptr;
}

void* stderrThread(void*) {
    char buf[2048];
    ssize_t n;
    while ((n = read(gStderrPipe[0], buf, sizeof(buf) - 1)) > 0) {
        if (buf[n - 1] == '\n') --n;
        buf[n] = 0;
        __android_log_write(ANDROID_LOG_ERROR, kTag, buf);
    }
    return nullptr;
}

void startLogRedirection() {
    if (gRedirectStarted) return;
    gRedirectStarted = true;
    setvbuf(stdout, nullptr, _IONBF, 0);
    if (pipe(gStdoutPipe) == 0) {
        dup2(gStdoutPipe[1], STDOUT_FILENO);
        pthread_t t;
        if (pthread_create(&t, nullptr, stdoutThread, nullptr) == 0) pthread_detach(t);
    }
    setvbuf(stderr, nullptr, _IONBF, 0);
    if (pipe(gStderrPipe) == 0) {
        dup2(gStderrPipe[1], STDERR_FILENO);
        pthread_t t;
        if (pthread_create(&t, nullptr, stderrThread, nullptr) == 0) pthread_detach(t);
    }
}

} // namespace

extern "C"
JNIEXPORT jint JNICALL
Java_top_izuna_foliaandroid_NodeBridge_startNode(JNIEnv* env, jclass /* clazz */,
                                                 jobjectArray arguments, jstring nodePath, jstring tmpDir,
                                                 jboolean redirectLogcat) {
    const char* np = env->GetStringUTFChars(nodePath, nullptr);
    setenv("NODE_PATH", np, 1);
    env->ReleaseStringUTFChars(nodePath, np);

    const char* tp = env->GetStringUTFChars(tmpDir, nullptr);
    setenv("TMPDIR", tp, 1);
    setenv("TMP", tp, 1);
    setenv("TEMP", tp, 1);
    env->ReleaseStringUTFChars(tmpDir, tp);

    // Keep everything node's libuv needs in one contiguous block of memory.
    jsize count = env->GetArrayLength(arguments);
    int totalSize = 0;
    for (jsize i = 0; i < count; i++) {
        jstring js = (jstring) env->GetObjectArrayElement(arguments, i);
        const char* s = env->GetStringUTFChars(js, nullptr);
        totalSize += (int) strlen(s) + 1;
        env->ReleaseStringUTFChars(js, s);
        env->DeleteLocalRef(js);
    }
    char* argsBuffer = (char*) calloc((size_t) totalSize, sizeof(char));
    char** argv = (char**) calloc((size_t) count + 1, sizeof(char*));
    char* pos = argsBuffer;
    for (jsize i = 0; i < count; i++) {
        jstring js = (jstring) env->GetObjectArrayElement(arguments, i);
        const char* s = env->GetStringUTFChars(js, nullptr);
        size_t len = strlen(s);
        memcpy(pos, s, len);
        pos[len] = 0;
        argv[i] = pos;
        pos += len + 1;
        env->ReleaseStringUTFChars(js, s);
        env->DeleteLocalRef(js);
    }
    argv[count] = nullptr;

    if (redirectLogcat) startLogRedirection();

    __android_log_write(ANDROID_LOG_INFO, kTag, "starting Node.js runtime");
    int code = node::Start(count, argv);
    __android_log_print(ANDROID_LOG_INFO, kTag, "Node.js runtime exited with %d", code);
    return code;
}
