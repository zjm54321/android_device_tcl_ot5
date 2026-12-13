// SPDX-License-Identifier: Apache-2.0
#include <ui/GraphicBufferMapper.h>

extern "C" [[gnu::visibility("default")]] android::status_t
_ZN7android19GraphicBufferMapper4lockEPK13native_handlejRKNS_4RectEPPvPiS9_(
        android::GraphicBufferMapper* self, buffer_handle_t handle, uint32_t usage,
        const android::Rect& bounds, void** vaddr, int32_t* outBytesPerPixel,
        int32_t* outBytesPerStride) {
    if (outBytesPerPixel) *outBytesPerPixel = -1;
    if (outBytesPerStride) *outBytesPerStride = -1;
    return self->lock(handle, usage, bounds, vaddr);
}

extern "C" [[gnu::visibility("default")]] android::status_t
_ZN7android19GraphicBufferMapper6unlockEPK13native_handle(
        android::GraphicBufferMapper* self, buffer_handle_t handle) {
    return self->unlock(handle, nullptr);
}
