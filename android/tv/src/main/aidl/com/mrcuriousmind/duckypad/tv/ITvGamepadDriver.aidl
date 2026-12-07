package com.mrcuriousmind.duckypad.tv;

interface ITvGamepadDriver {
    void destroy();
    int getUid();
    int probeAccess();
    int ensureSlot(int slot);
    void destroySlot(int slot);
    void sendState(
        int slot,
        int buttonsMask,
        int hat,
        int lx,
        int ly,
        int rx,
        int ry,
        int l2,
        int r2
    );
    void resetSlot(int slot);
}
