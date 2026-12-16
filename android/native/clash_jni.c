/*
 * JNI 桥接层：把 Java 的 ClashCore 调用转发给 Go 编译出的 libclash.so（mihomo 内核）。
 * 仅做字符串转换与错误缓存，不包含任何业务逻辑。
 */
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "libclash.h"

static char *g_last_error = NULL;

static void clear_error(void) {
    if (g_last_error != NULL) {
        free(g_last_error);
        g_last_error = NULL;
    }
}

static void save_error(const char *msg) {
    clear_error();
    g_last_error = strdup(msg != NULL ? msg : "");
}

static char *copy_jstring(JNIEnv *env, jstring value) {
    if (value == NULL) return strdup("");
    const char *chars = (*env)->GetStringUTFChars(env, value, NULL);
    char *copy = strdup(chars != NULL ? chars : "");
    if (chars != NULL) (*env)->ReleaseStringUTFChars(env, value, chars);
    return copy;
}

JNIEXPORT jint JNICALL
Java_com_etc_freeproxylist_core_ClashCore_nativeInit(JNIEnv *env, jclass cls,
                                                     jstring home, jstring versionName, jstring configYaml) {
    clear_error();
    char *c_home = copy_jstring(env, home);
    char *c_version = copy_jstring(env, versionName);
    char *c_config = copy_jstring(env, configYaml);
    char *err = NULL;
    int rc = coreInit(c_home, c_version, c_config, &err);
    if (rc != 0) {
        save_error(err != NULL ? err : "内核配置加载失败");
        if (err != NULL) coreFree(err);
    }
    free(c_home);
    free(c_version);
    free(c_config);
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_etc_freeproxylist_core_ClashCore_nativeStartTun(JNIEnv *env, jclass cls, jint fd,
                                                         jstring stack, jstring gateway, jstring portal,
                                                         jstring dns, jstring device) {
    char *c_stack = copy_jstring(env, stack);
    char *c_gateway = copy_jstring(env, gateway);
    char *c_portal = copy_jstring(env, portal);
    char *c_dns = copy_jstring(env, dns);
    char *c_device = copy_jstring(env, device);
    char *err = NULL;
    int rc = coreStartTun(fd, c_stack, c_gateway, c_portal, c_dns, c_device, &err);
    if (rc != 0) {
        save_error(err != NULL ? err : "TUN 启动失败");
        if (err != NULL) coreFree(err);
    } else {
        clear_error();
    }
    free(c_stack);
    free(c_gateway);
    free(c_portal);
    free(c_dns);
    free(c_device);
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_etc_freeproxylist_core_ClashCore_nativeStopTun(JNIEnv *env, jclass cls) {
    return coreStopTun();
}

JNIEXPORT jint JNICALL
Java_com_etc_freeproxylist_core_ClashCore_nativeStop(JNIEnv *env, jclass cls) {
    return coreStop();
}

JNIEXPORT jstring JNICALL
Java_com_etc_freeproxylist_core_ClashCore_nativeLastError(JNIEnv *env, jclass cls) {
    return (*env)->NewStringUTF(env, g_last_error != NULL ? g_last_error : "");
}

JNIEXPORT jstring JNICALL
Java_com_etc_freeproxylist_core_ClashCore_nativeVersion(JNIEnv *env, jclass cls) {
    char *version = coreVersion();
    jstring result = (*env)->NewStringUTF(env, version != NULL ? version : "");
    if (version != NULL) coreFree(version);
    return result;
}
