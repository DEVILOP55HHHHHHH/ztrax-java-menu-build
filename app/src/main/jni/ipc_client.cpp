#include "ipc_client.h"

#include <atomic>
#include <cerrno>
#include <chrono>
#include <cstddef>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <string>
#include <thread>

#include <android/log.h>
#include <poll.h>
#include <pthread.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

namespace mundo_ipc {

namespace {

constexpr const char* TAG = "MundoIpcNative";
constexpr const char* SOCKET_NAME = "belive_esp";

std::atomic<bool> g_running(false);
std::atomic<bool> g_connected(false);
std::atomic<int> g_fd(-1);
std::thread g_worker;
std::mutex g_lock;

Settings g_settings{0, 0, 0.0f, 0.0f};
AuthInfo g_auth{false, {0}, {0}};

void log(const char* msg) {
    // Keep it light; native logs are visible via logcat tag "MundoIpcNative".
    __android_log_print(4, TAG, "%s", msg);
}

socklen_t make_addr(sockaddr_un& addr, bool abstract) {
    std::memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    size_t n = std::strlen(SOCKET_NAME);
    if (abstract) {
        addr.sun_path[0] = '\0';
        std::memcpy(addr.sun_path + 1, SOCKET_NAME, n);
        return static_cast<socklen_t>(offsetof(sockaddr_un, sun_path) + 1 + n);
    }
    std::memcpy(addr.sun_path, SOCKET_NAME, n);
    return static_cast<socklen_t>(offsetof(sockaddr_un, sun_path) + n + 1);
}

int try_connect() {
    struct Candidate {
        const char* path;
        bool abstract;
    };
    // Java LocalServerSocket("belive_esp") uses the Android FILESYSTEM namespace.
    // Try the usual filesystem location first, then relative, then abstract.
    Candidate candidates[] = {
            {"/data/local/tmp/belive_esp", false},
            {"belive_esp", false},
            {SOCKET_NAME, true}
    };

    for (const Candidate& c : candidates) {
        int fd = ::socket(AF_UNIX, SOCK_STREAM, 0);
        if (fd < 0) continue;

        sockaddr_un addr;
        socklen_t len;
        if (c.abstract) {
            std::memset(&addr, 0, sizeof(addr));
            addr.sun_family = AF_UNIX;
            size_t n = std::strlen(SOCKET_NAME);
            addr.sun_path[0] = '\0';
            std::memcpy(addr.sun_path + 1, SOCKET_NAME, n);
            len = static_cast<socklen_t>(offsetof(sockaddr_un, sun_path) + 1 + n);
        } else {
            std::memset(&addr, 0, sizeof(addr));
            addr.sun_family = AF_UNIX;
            size_t n = std::strlen(c.path);
            if (n >= sizeof(addr.sun_path)) n = sizeof(addr.sun_path) - 1;
            std::memcpy(addr.sun_path, c.path, n);
            len = static_cast<socklen_t>(offsetof(sockaddr_un, sun_path) + n + 1);
        }

        if (::connect(fd, reinterpret_cast<sockaddr*>(&addr), len) == 0) {
            return fd;
        }
        ::close(fd);
    }
    return -1;
}

bool write_all(int fd, const unsigned char* buf, size_t len) {
    size_t off = 0;
    while (off < len) {
        ssize_t n = ::write(fd, buf + off, len - off);
        if (n > 0) {
            off += static_cast<size_t>(n);
            continue;
        }
        if (n < 0 && (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK)) continue;
        return false;
    }
    return true;
}

bool read_all(int fd, unsigned char* buf, size_t len) {
    size_t off = 0;
    while (off < len) {
        ssize_t n = ::read(fd, buf + off, len - off);
        if (n > 0) {
            off += static_cast<size_t>(n);
            continue;
        }
        if (n == 0) return false;
        if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) continue;
        return false;
    }
    return true;
}

void send_frame(unsigned char type, const unsigned char* payload, size_t len) {
    int fd = g_fd.load();
    if (fd < 0) return;
    unsigned char frame = type;
    std::lock_guard<std::mutex> lk(g_lock);
    if (!write_all(fd, &frame, 1)) return;
    if (len > 0 && payload != nullptr) write_all(fd, payload, len);
}

void handle_settings(int fd) {
    unsigned char p[15];
    if (!read_all(fd, p, sizeof(p))) return;

    Settings s;
    s.mask1 = p[0];
    s.mask2 = p[1];
    float aimDistance = 0.0f, aimHit = 0.0f;
    std::memcpy(&aimDistance, p + 3, sizeof(float));
    std::memcpy(&aimHit, p + 7, sizeof(float));
    s.aimDistance = aimDistance;
    s.aimHit = aimHit;

    {
        std::lock_guard<std::mutex> lk(g_lock);
        g_settings = s;
    }
}

void handle_auth_response(int fd) {
    unsigned char hdr[3];
    if (!read_all(fd, hdr, sizeof(hdr))) return;
    unsigned char success = hdr[0];
    size_t msgLen = hdr[1];
    size_t expLen = hdr[2];
    if (msgLen > 255 || expLen > 255) return;

    std::string msg(msgLen, '\0');
    std::string exp(expLen, '\0');
    if (msgLen > 0 && !read_all(fd, reinterpret_cast<unsigned char*>(&msg[0]), msgLen)) return;
    if (expLen > 0 && !read_all(fd, reinterpret_cast<unsigned char*>(&exp[0]), expLen)) return;

    std::lock_guard<std::mutex> lk(g_lock);
    g_auth.active = (success != 0);
    std::snprintf(g_auth.message, sizeof(g_auth.message), "%s", msg.c_str());
    std::snprintf(g_auth.expiry, sizeof(g_auth.expiry), "%s", exp.c_str());
}

void worker() {
    log("worker started");
    auto lastHeartbeat = std::chrono::steady_clock::now();
    auto lastAuth = lastHeartbeat;

    while (g_running.load()) {
        int fd = try_connect();
        if (fd < 0) {
            std::this_thread::sleep_for(std::chrono::milliseconds(1000));
            continue;
        }
        g_fd.store(fd);
        g_connected.store(true);
        log("connected to Java IPC bridge");

        while (g_running.load() && g_connected.load()) {
            auto now = std::chrono::steady_clock::now();
            if (now - lastHeartbeat >= std::chrono::seconds(2)) {
                send_frame(FRAME_ESP, nullptr, 0);
                lastHeartbeat = now;
            }
            if (now - lastAuth >= std::chrono::seconds(10)) {
                send_frame(FRAME_AUTH_REQUEST, nullptr, 0);
                lastAuth = now;
            }

            pollfd pfd{};
            pfd.fd = fd;
            pfd.events = POLLIN;
            int pr = ::poll(&pfd, 1, 200);
            if (pr <= 0) continue;
            if (pfd.revents & (POLLERR | POLLHUP | POLLNVAL)) break;

            unsigned char type = 0;
            if (!read_all(fd, &type, 1)) break;
            if (type == FRAME_SETTINGS) {
                handle_settings(fd);
            } else if (type == FRAME_AUTH_RESPONSE) {
                handle_auth_response(fd);
            } else {
                log("unexpected frame, reconnecting");
                break;
            }
        }

        g_connected.store(false);
        g_fd.store(-1);
        ::close(fd);
        log("disconnected, retrying...");
        std::this_thread::sleep_for(std::chrono::milliseconds(500));
    }
    log("worker stopped");
}

}  // namespace

void start() {
    if (g_running.exchange(true)) return;
    g_worker = std::thread(worker);
}

void stop() {
    if (!g_running.exchange(false)) return;
    int fd = g_fd.exchange(-1);
    if (fd >= 0) ::close(fd);
    g_connected.store(false);
    if (g_worker.joinable()) g_worker.join();
}

bool isConnected() {
    return g_connected.load();
}

void sendHeartbeat() {
    send_frame(FRAME_ESP, nullptr, 0);
}

void sendAuthRequest() {
    send_frame(FRAME_AUTH_REQUEST, nullptr, 0);
}

Settings getSettings() {
    std::lock_guard<std::mutex> lk(g_lock);
    return g_settings;
}

AuthInfo getAuthInfo() {
    std::lock_guard<std::mutex> lk(g_lock);
    return g_auth;
}

}  // namespace mundo_ipc

extern "C" {

JNIEXPORT void JNICALL
Java_com_bgmi_BoxApplication_nativeIpcStart(JNIEnv*, jclass) {
    mundo_ipc::start();
}

JNIEXPORT void JNICALL
Java_com_bgmi_BoxApplication_nativeIpcStop(JNIEnv*, jclass) {
    mundo_ipc::stop();
}

JNIEXPORT jboolean JNICALL
Java_com_bgmi_BoxApplication_nativeIpcIsConnected(JNIEnv*, jclass) {
    return mundo_ipc::isConnected() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_bgmi_BoxApplication_nativeIpcAuthInfo(JNIEnv* env, jclass) {
    mundo_ipc::AuthInfo info = mundo_ipc::getAuthInfo();
    std::string out = info.active ? "ACTIVE|" : "INACTIVE|";
    out += info.message;
    out += "|";
    out += info.expiry;
    return env->NewStringUTF(out.c_str());
}

}  // extern "C"
