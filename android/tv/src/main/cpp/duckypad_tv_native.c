#include <jni.h>
#include <stdint.h>
#include <string.h>
#include <stdio.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <pthread.h>
#include <sys/ioctl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <linux/uhid.h>

#define MAX_SLOTS 2

#define BACKEND_NONE   0
#define BACKEND_UHID   1
#define BACKEND_UINPUT 2

/* Logical DuckyPad button bits from Kotlin -> native */
#define DP_BIT_A      (1 << 0)
#define DP_BIT_B      (1 << 1)
#define DP_BIT_X      (1 << 2)
#define DP_BIT_Y      (1 << 3)
#define DP_BIT_L1     (1 << 4)
#define DP_BIT_R1     (1 << 5)
#define DP_BIT_L2     (1 << 6)
#define DP_BIT_R2     (1 << 7)
#define DP_BIT_SELECT (1 << 8)
#define DP_BIT_START  (1 << 9)
#define DP_BIT_MODE   (1 << 10)
#define DP_BIT_L3     (1 << 11)
#define DP_BIT_R3     (1 << 12)

/* Microsoft Xbox One Wireless / USB HID identity: 0x045E:0x02FD (matches AOSP Vendor_045e_Product_02fd.kl & Generic.kl) */
#define DUCKYPAD_VENDOR_ID   0x045E
#define DUCKYPAD_PRODUCT_ID  0x02FD
#define DUCKYPAD_VERSION     0x0903

static const uint8_t GAMEPAD_HID_RDESC[] = {
    0x05, 0x01,        /* Usage Page (Generic Desktop Ctrls) */
    0x09, 0x05,        /* Usage (Game Pad) */
    0xA1, 0x01,        /* Collection (Application) */
    0x85, 0x01,        /*   Report ID (1) */

    /* 4 Analog Stick Axes: X, Y, Z (RX), Rz (RY) - int16 (-32768..32767) */
    0x05, 0x01,        /*   Usage Page (Generic Desktop Ctrls) */
    0x09, 0x30,        /*   Usage (X) */
    0x09, 0x31,        /*   Usage (Y) */
    0x09, 0x32,        /*   Usage (Z) */
    0x09, 0x35,        /*   Usage (Rz) */
    0x16, 0x00, 0x80,  /*   Logical Minimum (-32768) */
    0x26, 0xFF, 0x7F,  /*   Logical Maximum (32767) */
    0x75, 0x10,        /*   Report Size (16) */
    0x95, 0x04,        /*   Report Count (4) */
    0x81, 0x02,        /*   Input (Data,Var,Abs) */

    /* 2 Analog Triggers: Brake (LT 0xC5), Accelerator (RT 0xC4) - uint16 (0..1023) */
    0x05, 0x02,        /*   Usage Page (Simulation Ctrls) */
    0x09, 0xC5,        /*   Usage (Brake) */
    0x09, 0xC4,        /*   Usage (Accelerator) */
    0x15, 0x00,        /*   Logical Minimum (0) */
    0x26, 0xFF, 0x03,  /*   Logical Maximum (1023) */
    0x75, 0x10,        /*   Report Size (16) */
    0x95, 0x02,        /*   Report Count (2) */
    0x81, 0x02,        /*   Input (Data,Var,Abs) */

    /* Hat Switch (D-Pad) 1..8 (0 = Neutral) + 4-bit padding */
    0x05, 0x01,        /*   Usage Page (Generic Desktop Ctrls) */
    0x09, 0x39,        /*   Usage (Hat switch) */
    0x15, 0x01,        /*   Logical Minimum (1) */
    0x25, 0x08,        /*   Logical Maximum (8) */
    0x35, 0x00,        /*   Physical Minimum (0) */
    0x46, 0x3B, 0x01,  /*   Physical Maximum (315) */
    0x65, 0x14,        /*   Unit (Degrees) */
    0x75, 0x04,        /*   Report Size (4) */
    0x95, 0x01,        /*   Report Count (1) */
    0x81, 0x42,        /*   Input (Data,Var,Abs,Null) */
    0x65, 0x00,        /*   Unit (None) */
    0x75, 0x04,        /*   Report Size (4) */
    0x95, 0x01,        /*   Report Count (1) */
    0x81, 0x03,        /*   Input (Const,Var,Abs) */

    /* 15 Buttons + 1-bit padding = 16 bits */
    0x05, 0x09,        /*   Usage Page (Button) */
    0x19, 0x01,        /*   Usage Minimum (Button 1) */
    0x29, 0x0F,        /*   Usage Maximum (Button 15) */
    0x15, 0x00,        /*   Logical Minimum (0) */
    0x25, 0x01,        /*   Logical Maximum (1) */
    0x75, 0x01,        /*   Report Size (1) */
    0x95, 0x0F,        /*   Report Count (15) */
    0x81, 0x02,        /*   Input (Data,Var,Abs) */
    0x75, 0x01,        /*   Report Size (1) */
    0x95, 0x01,        /*   Report Count (1) */
    0x81, 0x03,        /*   Input (Const,Var,Abs) */

    0xC0               /* End Collection */
};

typedef struct {
    int fd;
    int backend;
    int last_buttons;
    int last_hat;
    int last_lx;
    int last_ly;
    int last_rx;
    int last_ry;
    int last_l2;
    int last_r2;
    int last_errno;
} PadSlot;

static PadSlot g_slots[MAX_SLOTS] = {
    { -1, BACKEND_NONE, 0, 0, 0, 0, 0, 0, 0, 0, 0 },
    { -1, BACKEND_NONE, 0, 0, 0, 0, 0, 0, 0, 0, 0 }
};
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

static uint16_t map_logical_to_hid_buttons(int mask) {
    uint16_t hid = 0;
    if (mask & DP_BIT_A)      hid |= (1u << 0);  /* Btn 1  -> BTN_SOUTH */
    if (mask & DP_BIT_B)      hid |= (1u << 1);  /* Btn 2  -> BTN_EAST */
    /* bit 2 = BTN_C (skipped in standard gamepad mapping) */
    if (mask & DP_BIT_X)      hid |= (1u << 3);  /* Btn 4  -> BTN_NORTH (BUTTON_X) */
    if (mask & DP_BIT_Y)      hid |= (1u << 4);  /* Btn 5  -> BTN_WEST  (BUTTON_Y) */
    /* bit 5 = BTN_Z (skipped in standard gamepad mapping) */
    if (mask & DP_BIT_L1)     hid |= (1u << 6);  /* Btn 7  -> BTN_TL */
    if (mask & DP_BIT_R1)     hid |= (1u << 7);  /* Btn 8  -> BTN_TR */
    if (mask & DP_BIT_L2)     hid |= (1u << 8);  /* Btn 9  -> BTN_TL2 */
    if (mask & DP_BIT_R2)     hid |= (1u << 9);  /* Btn 10 -> BTN_TR2 */
    if (mask & DP_BIT_SELECT) hid |= (1u << 10); /* Btn 11 -> BTN_SELECT */
    if (mask & DP_BIT_START)  hid |= (1u << 11); /* Btn 12 -> BTN_START */
    if (mask & DP_BIT_MODE)   hid |= (1u << 12); /* Btn 13 -> BTN_MODE */
    if (mask & DP_BIT_L3)     hid |= (1u << 13); /* Btn 14 -> BTN_THUMBL */
    if (mask & DP_BIT_R3)     hid |= (1u << 14); /* Btn 15 -> BTN_THUMBR */
    return hid;
}

static int write_uhid_event(int fd, const struct uhid_event *ev) {
    const uint8_t *p = (const uint8_t *)ev;
    size_t rem = sizeof(*ev);
    while (rem > 0) {
        ssize_t n = write(fd, p, rem);
        if (n < 0) {
            if (errno == EINTR) continue;
            return -errno;
        }
        p += n;
        rem -= (size_t)n;
    }
    return 0;
}

static void send_uhid_report(int fd, int buttons, int hat, int lx, int ly, int rx, int ry, int l2, int r2) {
    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_INPUT2;
    ev.u.input2.size = 16;

    uint8_t *d = ev.u.input2.data;
    uint16_t hidBtns = map_logical_to_hid_buttons(buttons);
    int16_t s_lx = (int16_t)lx;
    int16_t s_ly = (int16_t)ly;
    int16_t s_rx = (int16_t)rx;
    int16_t s_ry = (int16_t)ry;
    uint16_t u_l2 = (uint16_t)l2;
    uint16_t u_r2 = (uint16_t)r2;

    d[0] = 0x01; /* Report ID 1 */
    d[1] = (uint8_t)(s_lx & 0xFF);
    d[2] = (uint8_t)((s_lx >> 8) & 0xFF);
    d[3] = (uint8_t)(s_ly & 0xFF);
    d[4] = (uint8_t)((s_ly >> 8) & 0xFF);
    d[5] = (uint8_t)(s_rx & 0xFF);
    d[6] = (uint8_t)((s_rx >> 8) & 0xFF);
    d[7] = (uint8_t)(s_ry & 0xFF);
    d[8] = (uint8_t)((s_ry >> 8) & 0xFF);
    d[9] = (uint8_t)(u_l2 & 0xFF);
    d[10] = (uint8_t)((u_l2 >> 8) & 0xFF);
    d[11] = (uint8_t)(u_r2 & 0xFF);
    d[12] = (uint8_t)((u_r2 >> 8) & 0xFF);
    d[13] = (uint8_t)(hat & 0x0F);
    d[14] = (uint8_t)(hidBtns & 0xFF);
    d[15] = (uint8_t)((hidBtns >> 8) & 0xFF);

    write_uhid_event(fd, &ev);
}

static void emit_uinput_ev(int fd, uint16_t type, uint16_t code, int32_t value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = value;
    write(fd, &ev, sizeof(ev));
}

static void hat_to_axes(int hat, int *hx, int *hy) {
    *hx = 0;
    *hy = 0;
    switch (hat) {
        case 1: *hx = 0;  *hy = -1; break;
        case 2: *hx = 1;  *hy = -1; break;
        case 3: *hx = 1;  *hy = 0;  break;
        case 4: *hx = 1;  *hy = 1;  break;
        case 5: *hx = 0;  *hy = 1;  break;
        case 6: *hx = -1; *hy = 1;  break;
        case 7: *hx = -1; *hy = 0;  break;
        case 8: *hx = -1; *hy = -1; break;
        default: break;
    }
}

static void send_uinput_report(PadSlot *slot, int buttons, int hat, int lx, int ly, int rx, int ry, int l2, int r2) {
    int fd = slot->fd;
    static const struct { int bit; uint16_t code; } btn_map[] = {
        { DP_BIT_A,      BTN_SOUTH },
        { DP_BIT_B,      BTN_EAST },
        { DP_BIT_X,      BTN_NORTH },
        { DP_BIT_Y,      BTN_WEST },
        { DP_BIT_L1,     BTN_TL },
        { DP_BIT_R1,     BTN_TR },
        { DP_BIT_L2,     BTN_TL2 },
        { DP_BIT_R2,     BTN_TR2 },
        { DP_BIT_SELECT, BTN_SELECT },
        { DP_BIT_START,  BTN_START },
        { DP_BIT_MODE,   BTN_MODE },
        { DP_BIT_L3,     BTN_THUMBL },
        { DP_BIT_R3,     BTN_THUMBR },
    };

    for (size_t i = 0; i < sizeof(btn_map) / sizeof(btn_map[0]); i++) {
        int now_down = (buttons & btn_map[i].bit) ? 1 : 0;
        int prev_down = (slot->last_buttons & btn_map[i].bit) ? 1 : 0;
        if (now_down != prev_down) {
            emit_uinput_ev(fd, EV_KEY, btn_map[i].code, now_down);
        }
    }

    if (hat != slot->last_hat) {
        int hx = 0, hy = 0;
        hat_to_axes(hat, &hx, &hy);
        emit_uinput_ev(fd, EV_ABS, ABS_HAT0X, hx);
        emit_uinput_ev(fd, EV_ABS, ABS_HAT0Y, hy);
    }
    if (lx != slot->last_lx) emit_uinput_ev(fd, EV_ABS, ABS_X, lx);
    if (ly != slot->last_ly) emit_uinput_ev(fd, EV_ABS, ABS_Y, ly);
    if (rx != slot->last_rx) emit_uinput_ev(fd, EV_ABS, ABS_Z, rx);
    if (ry != slot->last_ry) emit_uinput_ev(fd, EV_ABS, ABS_RZ, ry);
    if (l2 != slot->last_l2) emit_uinput_ev(fd, EV_ABS, ABS_BRAKE, l2);
    if (r2 != slot->last_r2) emit_uinput_ev(fd, EV_ABS, ABS_GAS, r2);

    emit_uinput_ev(fd, EV_SYN, SYN_REPORT, 0);
}

static int try_open_uhid(int slot_idx, int *out_errno) {
    int fd = open("/dev/uhid", O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        *out_errno = errno;
        return -1;
    }

    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_CREATE2;
    snprintf((char *)ev.u.create2.name, sizeof(ev.u.create2.name), "DuckyPad USB Gamepad P%d", slot_idx + 1);
    snprintf((char *)ev.u.create2.phys, sizeof(ev.u.create2.phys), "duckypad/usb/slot%d", slot_idx + 1);
    snprintf((char *)ev.u.create2.uniq, sizeof(ev.u.create2.uniq), "DUCKYPAD-P%d", slot_idx + 1);
    ev.u.create2.rd_size = (uint16_t)sizeof(GAMEPAD_HID_RDESC);
    memcpy(ev.u.create2.rd_data, GAMEPAD_HID_RDESC, sizeof(GAMEPAD_HID_RDESC));
    ev.u.create2.bus = BUS_USB;
    ev.u.create2.vendor = DUCKYPAD_VENDOR_ID;
    ev.u.create2.product = DUCKYPAD_PRODUCT_ID;
    ev.u.create2.version = DUCKYPAD_VERSION;
    ev.u.create2.country = 0;

    int rc = write_uhid_event(fd, &ev);
    if (rc < 0) {
        *out_errno = -rc;
        close(fd);
        return -1;
    }

    /* Send neutral initial report so hid-input immediately finishes probe */
    send_uhid_report(fd, 0, 0, 0, 0, 0, 0, 0, 0);
    return fd;
}

static void configure_uinput_abs(int fd, uint16_t code, int min_v, int max_v, int flat, int fuzz) {
#ifdef UI_ABS_SETUP
    struct uinput_abs_setup abs_setup;
    memset(&abs_setup, 0, sizeof(abs_setup));
    abs_setup.code = code;
    abs_setup.absinfo.minimum = min_v;
    abs_setup.absinfo.maximum = max_v;
    abs_setup.absinfo.flat = flat;
    abs_setup.absinfo.fuzz = fuzz;
    ioctl(fd, UI_ABS_SETUP, &abs_setup);
#endif
}

static int try_open_uinput(int slot_idx, int *out_errno) {
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) {
        *out_errno = errno;
        return -1;
    }

    ioctl(fd, UI_SET_EVBIT, EV_SYN);
    ioctl(fd, UI_SET_EVBIT, EV_KEY);
    ioctl(fd, UI_SET_EVBIT, EV_ABS);

    static const uint16_t keys[] = {
        BTN_SOUTH, BTN_EAST, BTN_NORTH, BTN_WEST,
        BTN_TL, BTN_TR, BTN_TL2, BTN_TR2,
        BTN_SELECT, BTN_START, BTN_MODE,
        BTN_THUMBL, BTN_THUMBR
    };
    for (size_t i = 0; i < sizeof(keys) / sizeof(keys[0]); i++) {
        ioctl(fd, UI_SET_KEYBIT, keys[i]);
    }

    static const uint16_t abs_codes[] = {
        ABS_X, ABS_Y, ABS_Z, ABS_RZ,
        ABS_BRAKE, ABS_GAS,
        ABS_HAT0X, ABS_HAT0Y
    };
    for (size_t i = 0; i < sizeof(abs_codes) / sizeof(abs_codes[0]); i++) {
        ioctl(fd, UI_SET_ABSBIT, abs_codes[i]);
    }

    int setup_done = 0;
#ifdef UI_DEV_SETUP
    struct uinput_setup usetup;
    memset(&usetup, 0, sizeof(usetup));
    usetup.id.bustype = BUS_USB;
    usetup.id.vendor = DUCKYPAD_VENDOR_ID;
    usetup.id.product = DUCKYPAD_PRODUCT_ID;
    usetup.id.version = DUCKYPAD_VERSION;
    snprintf(usetup.name, UINPUT_MAX_NAME_SIZE, "DuckyPad USB Gamepad P%d", slot_idx + 1);

    if (ioctl(fd, UI_DEV_SETUP, &usetup) == 0) {
        configure_uinput_abs(fd, ABS_X, -32768, 32767, 1024, 16);
        configure_uinput_abs(fd, ABS_Y, -32768, 32767, 1024, 16);
        configure_uinput_abs(fd, ABS_Z, -32768, 32767, 1024, 16);
        configure_uinput_abs(fd, ABS_RZ, -32768, 32767, 1024, 16);
        configure_uinput_abs(fd, ABS_BRAKE, 0, 1023, 0, 0);
        configure_uinput_abs(fd, ABS_GAS, 0, 1023, 0, 0);
        configure_uinput_abs(fd, ABS_HAT0X, -1, 1, 0, 0);
        configure_uinput_abs(fd, ABS_HAT0Y, -1, 1, 0, 0);
        setup_done = 1;
    }
#endif

    if (!setup_done) {
        struct uinput_user_dev uidev;
        memset(&uidev, 0, sizeof(uidev));
        snprintf(uidev.name, UINPUT_MAX_NAME_SIZE, "DuckyPad USB Gamepad P%d", slot_idx + 1);
        uidev.id.bustype = BUS_USB;
        uidev.id.vendor = DUCKYPAD_VENDOR_ID;
        uidev.id.product = DUCKYPAD_PRODUCT_ID;
        uidev.id.version = DUCKYPAD_VERSION;

        uidev.absmin[ABS_X] = -32768; uidev.absmax[ABS_X] = 32767; uidev.absflat[ABS_X] = 1024;
        uidev.absmin[ABS_Y] = -32768; uidev.absmax[ABS_Y] = 32767; uidev.absflat[ABS_Y] = 1024;
        uidev.absmin[ABS_Z] = -32768; uidev.absmax[ABS_Z] = 32767; uidev.absflat[ABS_Z] = 1024;
        uidev.absmin[ABS_RZ] = -32768; uidev.absmax[ABS_RZ] = 32767; uidev.absflat[ABS_RZ] = 1024;
        uidev.absmin[ABS_BRAKE] = 0; uidev.absmax[ABS_BRAKE] = 1023;
        uidev.absmin[ABS_GAS] = 0; uidev.absmax[ABS_GAS] = 1023;
        uidev.absmin[ABS_HAT0X] = -1; uidev.absmax[ABS_HAT0X] = 1;
        uidev.absmin[ABS_HAT0Y] = -1; uidev.absmax[ABS_HAT0Y] = 1;

        if (write(fd, &uidev, sizeof(uidev)) < 0) {
            *out_errno = errno;
            close(fd);
            return -1;
        }
    }

    if (ioctl(fd, UI_DEV_CREATE) < 0) {
        *out_errno = errno;
        close(fd);
        return -1;
    }
    return fd;
}

static void close_slot_locked(int slot_idx) {
    PadSlot *slot = &g_slots[slot_idx];
    if (slot->fd >= 0) {
        if (slot->backend == BACKEND_UHID) {
            struct uhid_event ev;
            memset(&ev, 0, sizeof(ev));
            ev.type = UHID_DESTROY;
            write_uhid_event(slot->fd, &ev);
        } else if (slot->backend == BACKEND_UINPUT) {
            ioctl(slot->fd, UI_DEV_DESTROY);
        }
        close(slot->fd);
    }
    slot->fd = -1;
    slot->backend = BACKEND_NONE;
    slot->last_buttons = 0;
    slot->last_hat = 0;
    slot->last_lx = 0;
    slot->last_ly = 0;
    slot->last_rx = 0;
    slot->last_ry = 0;
    slot->last_l2 = 0;
    slot->last_r2 = 0;
}

JNIEXPORT jint JNICALL
Java_com_mrcuriousmind_duckypad_tv_NativePadDriver_nativeEnsureSlot(JNIEnv *env, jclass clazz, jint slotNum) {
    (void)env;
    (void)clazz;
    int idx = (slotNum == 2) ? 1 : 0;

    pthread_mutex_lock(&g_lock);
    PadSlot *slot = &g_slots[idx];
    if (slot->fd >= 0 && slot->backend != BACKEND_NONE) {
        int b = slot->backend;
        pthread_mutex_unlock(&g_lock);
        return b;
    }

    int err_uhid = 0;
    int err_uinput = 0;
    int fd = try_open_uhid(idx, &err_uhid);
    if (fd >= 0) {
        slot->fd = fd;
        slot->backend = BACKEND_UHID;
        slot->last_errno = 0;
        pthread_mutex_unlock(&g_lock);
        return BACKEND_UHID;
    }

    fd = try_open_uinput(idx, &err_uinput);
    if (fd >= 0) {
        slot->fd = fd;
        slot->backend = BACKEND_UINPUT;
        slot->last_errno = 0;
        pthread_mutex_unlock(&g_lock);
        return BACKEND_UINPUT;
    }

    slot->last_errno = (err_uhid != 0) ? err_uhid : err_uinput;
    int ret = -(slot->last_errno > 0 ? slot->last_errno : EPERM);
    pthread_mutex_unlock(&g_lock);
    return ret;
}

JNIEXPORT void JNICALL
Java_com_mrcuriousmind_duckypad_tv_NativePadDriver_nativeDestroySlot(JNIEnv *env, jclass clazz, jint slotNum) {
    (void)env;
    (void)clazz;
    int idx = (slotNum == 2) ? 1 : 0;
    pthread_mutex_lock(&g_lock);
    close_slot_locked(idx);
    pthread_mutex_unlock(&g_lock);
}

JNIEXPORT void JNICALL
Java_com_mrcuriousmind_duckypad_tv_NativePadDriver_nativeSendState(
    JNIEnv *env, jclass clazz,
    jint slotNum,
    jint buttonsMask, jint hat,
    jint lx, jint ly, jint rx, jint ry,
    jint l2, jint r2
) {
    (void)env;
    (void)clazz;
    int idx = (slotNum == 2) ? 1 : 0;

    pthread_mutex_lock(&g_lock);
    PadSlot *slot = &g_slots[idx];
    if (slot->fd >= 0) {
        if (slot->backend == BACKEND_UHID) {
            send_uhid_report(slot->fd, buttonsMask, hat, lx, ly, rx, ry, l2, r2);
        } else if (slot->backend == BACKEND_UINPUT) {
            send_uinput_report(slot, buttonsMask, hat, lx, ly, rx, ry, l2, r2);
        }
        slot->last_buttons = buttonsMask;
        slot->last_hat = hat;
        slot->last_lx = lx;
        slot->last_ly = ly;
        slot->last_rx = rx;
        slot->last_ry = ry;
        slot->last_l2 = l2;
        slot->last_r2 = r2;
    }
    pthread_mutex_unlock(&g_lock);
}

JNIEXPORT jint JNICALL
Java_com_mrcuriousmind_duckypad_tv_NativePadDriver_nativeProbeAccess(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    int mask = 0;
    if (access("/dev/uhid", R_OK | W_OK) == 0) mask |= 1;
    if (access("/dev/uinput", W_OK) == 0) mask |= 2;
    return mask;
}
