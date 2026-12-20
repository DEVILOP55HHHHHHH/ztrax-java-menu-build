#ifndef MUNDO_IPC_CLIENT_H
#define MUNDO_IPC_CLIENT_H

#include <jni.h>

namespace mundo_ipc {

// Frame ids — must match com.bgmi.Component.IpcBridge
enum Frame : unsigned char {
    FRAME_ESP = 1,
    FRAME_SETTINGS = 2,
    FRAME_AUTH_REQUEST = 3,
    FRAME_AUTH_RESPONSE = 4
};

struct Settings {
    unsigned char mask1;
    unsigned char mask2;
    float aimDistance;
    float aimHit;
};

struct AuthInfo {
    bool active;
    char message[256];
    char expiry[256];
};

// Lifecycle (called from Java via JNI)
void start();
void stop();
bool isConnected();

// Manual triggers usable from other native code
void sendHeartbeat();
void sendAuthRequest();

Settings getSettings();
AuthInfo getAuthInfo();

}  // namespace mundo_ipc

#endif
