#include <jni.h>
#include <fcntl.h>
#include <stdio.h>
#include <unistd.h>
#include <string>
#include <vector>

int yue_server_main(int argc, char **argv);

static std::string to_string(JNIEnv *env, jstring value) {
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_de_localmusicai_android_NativeYueEngine_runEngine(JNIEnv *env, jclass,
                                                        jobjectArray args, jstring logPath) {
    const std::string path = to_string(env, logPath);
    int fd = open(path.c_str(), O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (fd >= 0) {
        dup2(fd, STDOUT_FILENO);
        dup2(fd, STDERR_FILENO);
        close(fd);
        setvbuf(stdout, nullptr, _IOLBF, 0);
        setvbuf(stderr, nullptr, _IOLBF, 0);
    }
    std::vector<std::string> values;
    const jsize count = env->GetArrayLength(args);
    for (jsize i = 0; i < count; ++i) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(args, i));
        values.push_back(to_string(env, item));
        env->DeleteLocalRef(item);
    }
    std::vector<char *> argv;
    for (auto &value : values) argv.push_back(value.data());
    argv.push_back(nullptr);
    const int result = yue_server_main(static_cast<int>(values.size()), argv.data());
    fprintf(stderr, "[LocalMusicAI] YuE2 engine exited: %d\n", result);
    fflush(stderr);
    return result;
}
