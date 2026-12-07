/*
 * TouchRS Virtual Gamepad via Linux /dev/uinput + optional physical gamepad evdev bridge.
 *
 * Runs inside the Shizuku UserService process (uid=2000 shell or root) so that both
 * /dev/uinput and /dev/input/event* are accessible with zero Binder IPC overhead for
 * physical gamepad forwarding.
 */

#include <jni.h>
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <sys/ioctl.h>
#include <linux/input.h>

#define TRS_UINPUT_IOCTL_BASE 'U'

#define TRS_UI_DEV_CREATE   _IO(TRS_UINPUT_IOCTL_BASE, 1)
#define TRS_UI_DEV_DESTROY  _IO(TRS_UINPUT_IOCTL_BASE, 2)
#define TRS_UI_SET_EVBIT    _IOW(TRS_UINPUT_IOCTL_BASE, 100, int)
#define TRS_UI_SET_KEYBIT   _IOW(TRS_UINPUT_IOCTL_BASE, 101, int)
#define TRS_UI_SET_ABSBIT   _IOW(TRS_UINPUT_IOCTL_BASE, 103, int)
#define TRS_UI_SET_FFBIT    _IOW(TRS_UINPUT_IOCTL_BASE, 107, int)

struct trs_input_id {
    uint16_t bustype;
    uint16_t vendor;
    uint16_t product;
    uint16_t version;
};

struct trs_uinput_setup {
    struct trs_input_id id;
    char name[80];
    uint32_t ff_effects_max;
};

struct trs_abs_setup {
    uint16_t code;
    struct input_absinfo absinfo;
};

#define TRS_UI_DEV_SETUP  _IOW(TRS_UINPUT_IOCTL_BASE, 3, struct trs_uinput_setup)
#define TRS_UI_ABS_SETUP  _IOW(TRS_UINPUT_IOCTL_BASE, 4, struct trs_abs_setup)

#ifndef EV_UINPUT
#define EV_UINPUT 0x0101
#endif
#define TRS_UI_FF_UPLOAD 1
#define TRS_UI_FF_ERASE  2

struct trs_ff_upload {
    uint32_t request_id;
    int32_t retval;
    struct ff_effect effect;
};

struct trs_ff_erase {
    uint32_t request_id;
    int32_t retval;
    uint32_t effect_id;
};

#define TRS_UI_BEGIN_FF_UPLOAD _IOWR(TRS_UINPUT_IOCTL_BASE, 200, struct trs_ff_upload)
#define TRS_UI_END_FF_UPLOAD   _IOW(TRS_UINPUT_IOCTL_BASE, 201, struct trs_ff_upload)
#define TRS_UI_BEGIN_FF_ERASE  _IOWR(TRS_UINPUT_IOCTL_BASE, 202, struct trs_ff_erase)
#define TRS_UI_END_FF_ERASE    _IOW(TRS_UINPUT_IOCTL_BASE, 203, struct trs_ff_erase)

/* Standard Xbox One S button codes (Android Vendor_045e_Product_02fd.kl) */
#define TRS_BTN_SOUTH   0x130
#define TRS_BTN_EAST    0x131
#define TRS_BTN_NORTH   0x133
#define TRS_BTN_WEST    0x134
#define TRS_BTN_TL      0x136
#define TRS_BTN_TR      0x137
#define TRS_BTN_TL2     0x138
#define TRS_BTN_TR2     0x139
#define TRS_BTN_SELECT  0x13A
#define TRS_BTN_BACK    0x09E
#define TRS_BTN_START   0x13B
#define TRS_BTN_MODE_STD 0x13C
#define TRS_BTN_MODE    0x0AC
#define TRS_BTN_THUMBL  0x13D
#define TRS_BTN_THUMBR  0x13E

#define TRS_BTN_DPAD_UP    0x220
#define TRS_BTN_DPAD_DOWN  0x221
#define TRS_BTN_DPAD_LEFT  0x222
#define TRS_BTN_DPAD_RIGHT 0x223

#define TRS_MAX_FF 16
#define TRS_AXIS_MODE_XBOX_Z_RZ     0
#define TRS_AXIS_MODE_GENERIC_RX_RY 1

#define TRS_BUS_VIRTUAL 0x0006
#define TRS_VENDOR_MS   0x045E
#define TRS_PRODUCT_X1S 0x02FD

#define TEST_BIT(arr, bit) (((arr)[(bit) / 8] >> ((bit) % 8)) & 1)

typedef struct {
    int min;
    int max;
    int valid;
} trs_axis_range;

typedef struct {
    int fd;
    int right_x_code;
    int right_y_code;
    volatile int running;
    pthread_t ff_thread;

    pthread_mutex_t write_lock;
    int touch_rx;
    int touch_ry;
    int touch_active;
    int phys_rx;
    int phys_ry;

    volatile int bridge_enabled;
    volatile int bridge_grab;
    pthread_t bridge_thread;
    int bridge_thread_started;

    pthread_mutex_t info_lock;
    char bridged_name[128];
    int bridged_grabbed;
} trs_gamepad;

static trs_gamepad *g_devs[256];
static pthread_mutex_t g_devs_lock = PTHREAD_MUTEX_INITIALIZER;

static const int g_key_codes[11] = {
    TRS_BTN_SOUTH, TRS_BTN_EAST, TRS_BTN_NORTH, TRS_BTN_WEST,
    TRS_BTN_TL, TRS_BTN_TR, TRS_BTN_BACK, TRS_BTN_START,
    TRS_BTN_MODE, TRS_BTN_THUMBL, TRS_BTN_THUMBR,
};

static int clamp_s16(int v) {
    if (v > 32767) return 32767;
    if (v < -32768) return -32768;
    return v;
}

static int clamp_u8(int v) {
    if (v > 255) return 255;
    if (v < 0) return 0;
    return v;
}

static int norm_stick(int val, const trs_axis_range *r) {
    if (!r->valid || r->max <= r->min) return clamp_s16(val);
    if (r->min == -32768 && r->max == 32767) return clamp_s16(val);
    double t = ((double)val - (double)r->min) / ((double)r->max - (double)r->min);
    if (t < 0.0) t = 0.0;
    if (t > 1.0) t = 1.0;
    int mapped = (int)(t * 65535.0 - 32768.0);
    return clamp_s16(mapped);
}

static int norm_trigger(int val, const trs_axis_range *r) {
    if (!r->valid || r->max <= r->min) return clamp_u8(val);
    if (r->min == 0 && r->max == 255) return clamp_u8(val);
    double t = ((double)val - (double)r->min) / ((double)r->max - (double)r->min);
    if (t < 0.0) t = 0.0;
    if (t > 1.0) t = 1.0;
    return clamp_u8((int)(t * 255.0 + 0.5));
}

static void store_dev(int fd, trs_gamepad *dev) {
    if (fd < 0 || fd >= 256) return;
    pthread_mutex_lock(&g_devs_lock);
    g_devs[fd] = dev;
    pthread_mutex_unlock(&g_devs_lock);
}

static trs_gamepad *get_dev(int fd) {
    if (fd < 0 || fd >= 256) return NULL;
    pthread_mutex_lock(&g_devs_lock);
    trs_gamepad *dev = g_devs[fd];
    pthread_mutex_unlock(&g_devs_lock);
    return dev;
}

static void write_events_raw(int fd, const struct input_event *events, int count) {
    if (fd < 0 || count <= 0) return;
    size_t total = (size_t)count * sizeof(struct input_event);
    const char *p = (const char *)events;
    size_t written = 0;
    while (written < total) {
        ssize_t w = write(fd, p + written, total - written);
        if (w < 0) {
            if (errno == EINTR) continue;
            if (errno == EAGAIN || errno == EWOULDBLOCK) {
                usleep(200);
                continue;
            }
            break;
        }
        written += (size_t)w;
    }
}

static void set_bridged_info(trs_gamepad *dev, const char *name, int grabbed) {
    pthread_mutex_lock(&dev->info_lock);
    if (name && name[0]) {
        snprintf(dev->bridged_name, sizeof(dev->bridged_name), "%s", name);
    } else {
        dev->bridged_name[0] = '\0';
    }
    dev->bridged_grabbed = grabbed;
    pthread_mutex_unlock(&dev->info_lock);
}

static void reset_virtual_physical_state(trs_gamepad *dev) {
    struct input_event evs[20];
    memset(evs, 0, sizeof(evs));
    int n = 0;
    for (int i = 0; i < 11; i++) {
        evs[n].type = EV_KEY;
        evs[n].code = (uint16_t)g_key_codes[i];
        evs[n].value = 0;
        n++;
    }
    const int reset_axes[6] = {ABS_X, ABS_Y, ABS_BRAKE, ABS_GAS, ABS_HAT0X, ABS_HAT0Y};
    for (int i = 0; i < 6; i++) {
        evs[n].type = EV_ABS;
        evs[n].code = (uint16_t)reset_axes[i];
        evs[n].value = 0;
        n++;
    }
    pthread_mutex_lock(&dev->write_lock);
    dev->phys_rx = 0;
    dev->phys_ry = 0;
    if (!dev->touch_active) {
        evs[n].type = EV_ABS;
        evs[n].code = (uint16_t)dev->right_x_code;
        evs[n].value = 0;
        n++;
        evs[n].type = EV_ABS;
        evs[n].code = (uint16_t)dev->right_y_code;
        evs[n].value = 0;
        n++;
    }
    evs[n].type = EV_SYN;
    evs[n].code = SYN_REPORT;
    evs[n].value = 0;
    n++;
    write_events_raw(dev->fd, evs, n);
    pthread_mutex_unlock(&dev->write_lock);
}

/* ── Physical gamepad discovery & evdev bridge thread ──────────────────────── */

static int open_physical_gamepad(
        char *out_name, size_t out_name_size,
        trs_axis_range ranges[ABS_MAX + 1],
        int *out_rs_x_code, int *out_rs_y_code,
        int *out_lt_code, int *out_rt_code) {
    DIR *dir = opendir("/dev/input");
    if (!dir) return -1;

    struct dirent *ent;
    int found_fd = -1;
    while ((ent = readdir(dir)) != NULL) {
        if (strncmp(ent->d_name, "event", 5) != 0) continue;
        char path[64];
        snprintf(path, sizeof(path), "/dev/input/%s", ent->d_name);
        int fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
        if (fd < 0) continue;

        struct input_id id;
        memset(&id, 0, sizeof(id));
        if (ioctl(fd, EVIOCGID, &id) < 0) {
            close(fd);
            continue;
        }
        /* Never capture our own virtual Xbox One S controller! */
        if (id.bustype == TRS_BUS_VIRTUAL &&
            id.vendor == TRS_VENDOR_MS &&
            id.product == TRS_PRODUCT_X1S) {
            close(fd);
            continue;
        }

        unsigned char ev_bits[(EV_MAX / 8) + 1];
        unsigned char key_bits[(KEY_MAX / 8) + 1];
        unsigned char abs_bits[(ABS_MAX / 8) + 1];
        memset(ev_bits, 0, sizeof(ev_bits));
        memset(key_bits, 0, sizeof(key_bits));
        memset(abs_bits, 0, sizeof(abs_bits));

        ioctl(fd, EVIOCGBIT(0, sizeof(ev_bits)), ev_bits);
        if (!TEST_BIT(ev_bits, EV_KEY) || !TEST_BIT(ev_bits, EV_ABS)) {
            close(fd);
            continue;
        }
        ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(key_bits)), key_bits);
        ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(abs_bits)), abs_bits);

        int is_gamepad = TEST_BIT(key_bits, TRS_BTN_SOUTH) &&
                         (TEST_BIT(abs_bits, ABS_X) || TEST_BIT(abs_bits, ABS_Y));
        if (!is_gamepad) {
            close(fd);
            continue;
        }

        memset(out_name, 0, out_name_size);
        if (ioctl(fd, EVIOCGNAME((int)out_name_size - 1), out_name) < 0 || out_name[0] == '\0') {
            snprintf(out_name, out_name_size, "Gamepad (%s)", ent->d_name);
        }

        memset(ranges, 0, sizeof(trs_axis_range) * (ABS_MAX + 1));
        const int query_axes[] = {
            ABS_X, ABS_Y, ABS_Z, ABS_RX, ABS_RY, ABS_RZ,
            ABS_GAS, ABS_BRAKE, ABS_HAT0X, ABS_HAT0Y
        };
        for (size_t i = 0; i < sizeof(query_axes) / sizeof(query_axes[0]); i++) {
            int c = query_axes[i];
            if (TEST_BIT(abs_bits, c)) {
                struct input_absinfo ai;
                memset(&ai, 0, sizeof(ai));
                if (ioctl(fd, EVIOCGABS(c), &ai) == 0) {
                    ranges[c].min = ai.minimum;
                    ranges[c].max = ai.maximum;
                    ranges[c].valid = 1;
                }
            }
        }

        /* Determine physical right-stick & trigger axis layout */
        int has_rx_ry = TEST_BIT(abs_bits, ABS_RX) && TEST_BIT(abs_bits, ABS_RY);
        int has_brake_gas = TEST_BIT(abs_bits, ABS_BRAKE) || TEST_BIT(abs_bits, ABS_GAS);
        int has_z_rz = TEST_BIT(abs_bits, ABS_Z) && TEST_BIT(abs_bits, ABS_RZ);

        if (has_brake_gas && has_z_rz && !has_rx_ry) {
            *out_rs_x_code = ABS_Z;
            *out_rs_y_code = ABS_RZ;
            *out_lt_code = ABS_BRAKE;
            *out_rt_code = ABS_GAS;
        } else if (has_rx_ry) {
            *out_rs_x_code = ABS_RX;
            *out_rs_y_code = ABS_RY;
            *out_lt_code = has_brake_gas ? ABS_BRAKE : ABS_Z;
            *out_rt_code = has_brake_gas ? ABS_GAS : ABS_RZ;
        } else {
            *out_rs_x_code = ABS_Z;
            *out_rs_y_code = ABS_RZ;
            *out_lt_code = ABS_BRAKE;
            *out_rt_code = ABS_GAS;
        }

        found_fd = fd;
        break;
    }
    closedir(dir);
    return found_fd;
}

static int map_phys_button(int code) {
    switch (code) {
        case TRS_BTN_SOUTH:    return TRS_BTN_SOUTH;
        case TRS_BTN_EAST:     return TRS_BTN_EAST;
        case TRS_BTN_NORTH:    return TRS_BTN_NORTH;
        case TRS_BTN_WEST:     return TRS_BTN_WEST;
        case TRS_BTN_TL:       return TRS_BTN_TL;
        case TRS_BTN_TR:       return TRS_BTN_TR;
        case TRS_BTN_SELECT:
        case TRS_BTN_BACK:     return TRS_BTN_BACK;
        case TRS_BTN_START:    return TRS_BTN_START;
        case TRS_BTN_MODE_STD:
        case TRS_BTN_MODE:     return TRS_BTN_MODE;
        case TRS_BTN_THUMBL:   return TRS_BTN_THUMBL;
        case TRS_BTN_THUMBR:   return TRS_BTN_THUMBR;
        default:               return -1;
    }
}

static void *phys_bridge_thread(void *arg) {
    trs_gamepad *dev = (trs_gamepad *)arg;
    trs_axis_range ranges[ABS_MAX + 1];
    char name[128];
    int rs_x_code = ABS_Z, rs_y_code = ABS_RZ;
    int lt_code = ABS_BRAKE, rt_code = ABS_GAS;
    int phys_fd = -1;
    int grabbed = 0;

    int dpad_l = 0, dpad_r = 0, dpad_u = 0, dpad_d = 0;
    struct input_event out_buf[64];
    int out_n = 0;

    while (dev->running) {
        if (!dev->bridge_enabled) {
            if (phys_fd >= 0) {
                if (grabbed) {
                    ioctl(phys_fd, EVIOCGRAB, (void *)0);
                    grabbed = 0;
                }
                close(phys_fd);
                phys_fd = -1;
                set_bridged_info(dev, NULL, 0);
                reset_virtual_physical_state(dev);
            }
            usleep(100000);
            continue;
        }

        if (phys_fd < 0) {
            phys_fd = open_physical_gamepad(
                name, sizeof(name), ranges,
                &rs_x_code, &rs_y_code, &lt_code, &rt_code);
            if (phys_fd < 0) {
                set_bridged_info(dev, NULL, 0);
                usleep(500000);
                continue;
            }
            grabbed = 0;
            if (dev->bridge_grab) {
                if (ioctl(phys_fd, EVIOCGRAB, (void *)1) == 0) {
                    grabbed = 1;
                }
            }
            dpad_l = dpad_r = dpad_u = dpad_d = 0;
            out_n = 0;
            set_bridged_info(dev, name, grabbed);
        }

        /* Dynamically sync EVIOCGRAB if user toggled the sub-option */
        int want_grab = dev->bridge_grab ? 1 : 0;
        if (want_grab != grabbed) {
            if (want_grab) {
                if (ioctl(phys_fd, EVIOCGRAB, (void *)1) == 0) grabbed = 1;
            } else {
                ioctl(phys_fd, EVIOCGRAB, (void *)0);
                grabbed = 0;
            }
            set_bridged_info(dev, name, grabbed);
        }

        struct pollfd pfd;
        pfd.fd = phys_fd;
        pfd.events = POLLIN;
        pfd.revents = 0;
        int pr = poll(&pfd, 1, 100);
        if (pr < 0) {
            if (errno == EINTR) continue;
            goto disconnect;
        }
        if (pr == 0) continue;
        if (pfd.revents & (POLLERR | POLLHUP | POLLNVAL)) {
            goto disconnect;
        }

        struct input_event in_evs[32];
        ssize_t bytes = read(phys_fd, in_evs, sizeof(in_evs));
        if (bytes <= 0) {
            if (bytes < 0 && (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR)) {
                continue;
            }
            goto disconnect;
        }

        int count = (int)(bytes / (ssize_t)sizeof(struct input_event));
        for (int i = 0; i < count; i++) {
            struct input_event *e = &in_evs[i];
            if (e->type == EV_KEY) {
                if (e->code == TRS_BTN_TL2 && !ranges[lt_code].valid) {
                    if (out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = ABS_BRAKE;
                        out_buf[out_n].value = e->value ? 255 : 0;
                        out_n++;
                    }
                } else if (e->code == TRS_BTN_TR2 && !ranges[rt_code].valid) {
                    if (out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = ABS_GAS;
                        out_buf[out_n].value = e->value ? 255 : 0;
                        out_n++;
                    }
                } else if (e->code == TRS_BTN_DPAD_LEFT || e->code == TRS_BTN_DPAD_RIGHT) {
                    if (e->code == TRS_BTN_DPAD_LEFT) dpad_l = e->value ? 1 : 0;
                    else dpad_r = e->value ? 1 : 0;
                    if (out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = ABS_HAT0X;
                        out_buf[out_n].value = dpad_r - dpad_l;
                        out_n++;
                    }
                } else if (e->code == TRS_BTN_DPAD_UP || e->code == TRS_BTN_DPAD_DOWN) {
                    if (e->code == TRS_BTN_DPAD_UP) dpad_u = e->value ? 1 : 0;
                    else dpad_d = e->value ? 1 : 0;
                    if (out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = ABS_HAT0Y;
                        out_buf[out_n].value = dpad_d - dpad_u;
                        out_n++;
                    }
                } else {
                    int mapped = map_phys_button(e->code);
                    if (mapped >= 0 && out_n < 60) {
                        out_buf[out_n].type = EV_KEY;
                        out_buf[out_n].code = (uint16_t)mapped;
                        out_buf[out_n].value = e->value ? 1 : 0;
                        out_n++;
                    }
                }
            } else if (e->type == EV_ABS) {
                if (e->code == ABS_X || e->code == ABS_Y) {
                    if (out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = e->code;
                        out_buf[out_n].value = norm_stick(e->value, &ranges[e->code]);
                        out_n++;
                    }
                } else if (e->code == lt_code) {
                    if (out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = ABS_BRAKE;
                        out_buf[out_n].value = norm_trigger(e->value, &ranges[e->code]);
                        out_n++;
                    }
                } else if (e->code == rt_code) {
                    if (out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = ABS_GAS;
                        out_buf[out_n].value = norm_trigger(e->value, &ranges[e->code]);
                        out_n++;
                    }
                } else if (e->code == ABS_HAT0X || e->code == ABS_HAT0Y) {
                    int v = e->value < 0 ? -1 : (e->value > 0 ? 1 : 0);
                    if (out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = e->code;
                        out_buf[out_n].value = v;
                        out_n++;
                    }
                } else if (e->code == rs_x_code) {
                    int v = norm_stick(e->value, &ranges[e->code]);
                    pthread_mutex_lock(&dev->write_lock);
                    dev->phys_rx = v;
                    int forward = !dev->touch_active;
                    pthread_mutex_unlock(&dev->write_lock);
                    if (forward && out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = (uint16_t)dev->right_x_code;
                        out_buf[out_n].value = v;
                        out_n++;
                    }
                } else if (e->code == rs_y_code) {
                    int v = norm_stick(e->value, &ranges[e->code]);
                    pthread_mutex_lock(&dev->write_lock);
                    dev->phys_ry = v;
                    int forward = !dev->touch_active;
                    pthread_mutex_unlock(&dev->write_lock);
                    if (forward && out_n < 60) {
                        out_buf[out_n].type = EV_ABS;
                        out_buf[out_n].code = (uint16_t)dev->right_y_code;
                        out_buf[out_n].value = v;
                        out_n++;
                    }
                }
            } else if (e->type == EV_SYN && e->code == SYN_REPORT) {
                if (out_n > 0) {
                    out_buf[out_n].type = EV_SYN;
                    out_buf[out_n].code = SYN_REPORT;
                    out_buf[out_n].value = 0;
                    out_n++;
                    pthread_mutex_lock(&dev->write_lock);
                    write_events_raw(dev->fd, out_buf, out_n);
                    pthread_mutex_unlock(&dev->write_lock);
                    out_n = 0;
                }
            }
        }
        continue;

disconnect:
        if (phys_fd >= 0) {
            if (grabbed) {
                ioctl(phys_fd, EVIOCGRAB, (void *)0);
                grabbed = 0;
            }
            close(phys_fd);
            phys_fd = -1;
        }
        set_bridged_info(dev, NULL, 0);
        reset_virtual_physical_state(dev);
        usleep(300000);
    }

    if (phys_fd >= 0) {
        if (grabbed) {
            ioctl(phys_fd, EVIOCGRAB, (void *)0);
        }
        close(phys_fd);
    }
    set_bridged_info(dev, NULL, 0);
    return NULL;
}

/* Acknowledge FF upload/erase requests so kernel / clients never stall on rumble. */
static void *ff_reader_thread(void *arg) {
    trs_gamepad *dev = (trs_gamepad *)arg;
    struct input_event ev;
    while (dev->running) {
        ssize_t n = read(dev->fd, &ev, sizeof(ev));
        if (n == (ssize_t)sizeof(ev)) {
            if (ev.type == EV_UINPUT) {
                if (ev.code == TRS_UI_FF_UPLOAD) {
                    struct trs_ff_upload up;
                    memset(&up, 0, sizeof(up));
                    up.request_id = (uint32_t)ev.value;
                    if (ioctl(dev->fd, TRS_UI_BEGIN_FF_UPLOAD, &up) == 0) {
                        up.retval = 0;
                        ioctl(dev->fd, TRS_UI_END_FF_UPLOAD, &up);
                    }
                } else if (ev.code == TRS_UI_FF_ERASE) {
                    struct trs_ff_erase er;
                    memset(&er, 0, sizeof(er));
                    er.request_id = (uint32_t)ev.value;
                    if (ioctl(dev->fd, TRS_UI_BEGIN_FF_ERASE, &er) == 0) {
                        er.retval = 0;
                        ioctl(dev->fd, TRS_UI_END_FF_ERASE, &er);
                    }
                }
            }
            continue;
        }
        if (n < 0 && errno == EINTR) continue;
        usleep(2000);
    }
    return NULL;
}

JNIEXPORT jint JNICALL
Java_com_touchrs_app_gamepad_NativeUinputDevice_nativeCreate(
        JNIEnv *env, jclass clazz, jint axisMode) {
    int fd = open("/dev/uinput", O_RDWR | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return -errno;

    if (ioctl(fd, TRS_UI_SET_EVBIT, EV_KEY) < 0 ||
        ioctl(fd, TRS_UI_SET_EVBIT, EV_ABS) < 0) {
        int e = errno;
        close(fd);
        return -e;
    }

    for (int i = 0; i < 11; i++) {
        if (ioctl(fd, TRS_UI_SET_KEYBIT, g_key_codes[i]) < 0) {
            int e = errno;
            close(fd);
            return -e;
        }
    }

    int rxCode = (axisMode == TRS_AXIS_MODE_GENERIC_RX_RY) ? ABS_RX : ABS_Z;
    int ryCode = (axisMode == TRS_AXIS_MODE_GENERIC_RX_RY) ? ABS_RY : ABS_RZ;

    struct {
        int code;
        int min;
        int max;
    } axes[8] = {
        {ABS_X, -32768, 32767},
        {ABS_Y, -32768, 32767},
        {rxCode, -32768, 32767},
        {ryCode, -32768, 32767},
        {ABS_BRAKE, 0, 255},
        {ABS_GAS, 0, 255},
        {ABS_HAT0X, -1, 1},
        {ABS_HAT0Y, -1, 1},
    };

    for (int i = 0; i < 8; i++) {
        struct trs_abs_setup abs_setup;
        memset(&abs_setup, 0, sizeof(abs_setup));
        abs_setup.code = (uint16_t)axes[i].code;
        abs_setup.absinfo.value = 0;
        abs_setup.absinfo.minimum = axes[i].min;
        abs_setup.absinfo.maximum = axes[i].max;
        if (ioctl(fd, TRS_UI_ABS_SETUP, &abs_setup) < 0 ||
            ioctl(fd, TRS_UI_SET_ABSBIT, axes[i].code) < 0) {
            int e = errno;
            close(fd);
            return -e;
        }
    }

    uint32_t ff_max = 0;
    if (ioctl(fd, TRS_UI_SET_EVBIT, EV_FF) == 0 &&
        ioctl(fd, TRS_UI_SET_FFBIT, FF_RUMBLE) == 0) {
        ioctl(fd, TRS_UI_SET_FFBIT, FF_GAIN);
        ff_max = TRS_MAX_FF;
    }

    struct trs_uinput_setup setup;
    memset(&setup, 0, sizeof(setup));
    setup.id.bustype = TRS_BUS_VIRTUAL;
    setup.id.vendor = TRS_VENDOR_MS;
    setup.id.product = TRS_PRODUCT_X1S;
    setup.id.version = 0x0001;
    snprintf(setup.name, sizeof(setup.name), "%s", "Xbox One S Controller");
    setup.ff_effects_max = ff_max;

    if (ioctl(fd, TRS_UI_DEV_SETUP, &setup) < 0) {
        int e = errno;
        close(fd);
        return -e;
    }
    if (ioctl(fd, TRS_UI_DEV_CREATE) < 0) {
        int e = errno;
        close(fd);
        return -e;
    }

    trs_gamepad *dev = (trs_gamepad *)calloc(1, sizeof(trs_gamepad));
    if (!dev) {
        ioctl(fd, TRS_UI_DEV_DESTROY);
        close(fd);
        return -ENOMEM;
    }
    dev->fd = fd;
    dev->right_x_code = rxCode;
    dev->right_y_code = ryCode;
    dev->running = 1;
    pthread_mutex_init(&dev->write_lock, NULL);
    pthread_mutex_init(&dev->info_lock, NULL);
    store_dev(fd, dev);
    if (ff_max > 0) {
        pthread_create(&dev->ff_thread, NULL, ff_reader_thread, dev);
    }
    if (pthread_create(&dev->bridge_thread, NULL, phys_bridge_thread, dev) == 0) {
        dev->bridge_thread_started = 1;
    }
    return fd;
}

JNIEXPORT void JNICALL
Java_com_touchrs_app_gamepad_NativeUinputDevice_nativeSetRightStick(
        JNIEnv *env, jclass clazz, jint fd, jint rightX, jint rightY) {
    trs_gamepad *dev = get_dev(fd);
    if (!dev || dev->fd < 0) return;

    int rx = clamp_s16(rightX);
    int ry = clamp_s16(rightY);

    pthread_mutex_lock(&dev->write_lock);
    dev->touch_rx = rx;
    dev->touch_ry = ry;
    dev->touch_active = (rx != 0 || ry != 0) ? 1 : 0;

    int out_x = dev->touch_active ? rx : (dev->bridge_enabled ? dev->phys_rx : 0);
    int out_y = dev->touch_active ? ry : (dev->bridge_enabled ? dev->phys_ry : 0);

    struct input_event events[3];
    memset(events, 0, sizeof(events));
    events[0].type = EV_ABS;
    events[0].code = (uint16_t)dev->right_x_code;
    events[0].value = out_x;

    events[1].type = EV_ABS;
    events[1].code = (uint16_t)dev->right_y_code;
    events[1].value = out_y;

    events[2].type = EV_SYN;
    events[2].code = SYN_REPORT;
    events[2].value = 0;

    write_events_raw(dev->fd, events, 3);
    pthread_mutex_unlock(&dev->write_lock);
}

JNIEXPORT void JNICALL
Java_com_touchrs_app_gamepad_NativeUinputDevice_nativeSetPhysicalBridge(
        JNIEnv *env, jclass clazz, jint fd, jint enabled, jint grab) {
    trs_gamepad *dev = get_dev(fd);
    if (!dev) return;
    dev->bridge_grab = grab ? 1 : 0;
    dev->bridge_enabled = enabled ? 1 : 0;
}

JNIEXPORT jstring JNICALL
Java_com_touchrs_app_gamepad_NativeUinputDevice_nativeGetBridgedDeviceName(
        JNIEnv *env, jclass clazz, jint fd) {
    trs_gamepad *dev = get_dev(fd);
    if (!dev) return (*env)->NewStringUTF(env, "");

    char buf[160];
    buf[0] = '\0';
    pthread_mutex_lock(&dev->info_lock);
    if (dev->bridged_name[0] != '\0') {
        if (dev->bridged_grabbed) {
            snprintf(buf, sizeof(buf), "%s (独占接管)", dev->bridged_name);
        } else {
            snprintf(buf, sizeof(buf), "%s (镜像)", dev->bridged_name);
        }
    }
    pthread_mutex_unlock(&dev->info_lock);
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT void JNICALL
Java_com_touchrs_app_gamepad_NativeUinputDevice_nativeDestroy(
        JNIEnv *env, jclass clazz, jint fd) {
    trs_gamepad *dev = get_dev(fd);
    if (!dev) return;
    store_dev(fd, NULL);

    dev->bridge_enabled = 0;
    dev->running = 0;
    if (dev->bridge_thread_started) {
        pthread_join(dev->bridge_thread, NULL);
        dev->bridge_thread_started = 0;
    }
    if (dev->ff_thread) {
        pthread_join(dev->ff_thread, NULL);
        dev->ff_thread = 0;
    }

    if (dev->fd >= 0) {
        struct input_event zero[3];
        memset(zero, 0, sizeof(zero));
        zero[0].type = EV_ABS;
        zero[0].code = (uint16_t)dev->right_x_code;
        zero[0].value = 0;
        zero[1].type = EV_ABS;
        zero[1].code = (uint16_t)dev->right_y_code;
        zero[1].value = 0;
        zero[2].type = EV_SYN;
        zero[2].code = SYN_REPORT;
        zero[2].value = 0;
        write_events_raw(dev->fd, zero, 3);

        ioctl(dev->fd, TRS_UI_DEV_DESTROY);
        close(dev->fd);
        dev->fd = -1;
    }

    pthread_mutex_destroy(&dev->write_lock);
    pthread_mutex_destroy(&dev->info_lock);
    free(dev);
}
