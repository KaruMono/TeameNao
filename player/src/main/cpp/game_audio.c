// Modified 2026-12-29: Updated the JNI symbol for org.teamenao.player.GameAudio.
// Adapter for the bundled arm64 engine builds. Do not load another engine into the process.
#include <jni.h>
#include <dlfcn.h>

JNIEXPORT jboolean JNICALL
Java_org_teamenao_player_GameAudio_adjust(JNIEnv *env, jobject self, jboolean kr, jboolean active) {
    void *lib = dlopen(kr ? "libkrkrsdl3.so" : "libartemis.so", RTLD_NOW | RTLD_NOLOAD);
    if (!lib) return JNI_FALSE;
    int ok = 0;
    if (kr) {
        static int saved = -1;
        int *volume = dlsym(lib, "_ZN22tTJSNI_WaveSoundBuffer12GlobalVolumeE");
        void (*set)(int) = dlsym(lib, "_ZN22tTJSNI_WaveSoundBuffer15SetGlobalVolumeEi");
        if (volume && set) {
            if (!active && saved < 0) {
                saved = *volume;
                set(0);
            } else if (active && saved >= 0) {
                if (*volume == 0) set(saved);
                saved = -1;
            }
            ok = 1;
        }
    } else {
        void (*pause_all)(void) = dlsym(lib, "_ZN7artemis12CSoundDevice16PauseAllInstanceEv");
        void (*resume_all)(void) = dlsym(lib, "_ZN7artemis12CSoundDevice17ResumeAllInstanceEv");
        if (pause_all && resume_all) {
            if (active) resume_all();
            else pause_all();
            ok = 1;
        }
    }
    dlclose(lib);
    return ok;
}
