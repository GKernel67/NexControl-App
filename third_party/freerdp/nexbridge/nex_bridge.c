/*
 * NexControl native bridge for FreeRDP (libnexrdp.so).
 *
 * Uploads changed rectangles of FreeRDP's software framebuffer (rdpGdi::primary_buffer) into an OpenGL ES
 * texture owned by NexControl's render thread (glTexSubImage2D of the dirty rectangle only). The render thread
 * then draws that texture with the current zoom and pan, so neither the UI thread nor the CPU ever touches the
 * whole desktop again for a small change, and zooming or panning costs one cheap GPU draw.
 *
 * Threading: nativeUpload runs on the render thread with its EGL context current. It holds FreeRDP's update
 * lock while it reads the framebuffer; FreeRDP holds the same lock from BeginPaint to EndPaint and while
 * resizing the framebuffer (gdi_resize_ex), so an upload never sees a half-drawn frame or a freed buffer.
 * Before FreeRDP frees the GDI on disconnect, the Java side disables the target (nativeSetEnabled(false),
 * called from the OnDisconnecting callback), which waits for any upload in progress.
 *
 * Also installs FreeRDP's RetryDialog hook so auto-reconnect attempts reach the UI, and exposes the network
 * characteristics measured by the server (RTT, bandwidth) and which codecs the server actually sends (recorded
 * by thin wrappers around FreeRDP's bitmap, surface-bits and graphics-pipeline handlers).
 *
 * Written for NexControl. Licensed like the rest of NexControl's sources.
 */
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include <android/log.h>
#include <GLES2/gl2.h>

#include <freerdp/freerdp.h>
#include <freerdp/autodetect.h>
#include <freerdp/channels/rdpgfx.h>
#include <freerdp/client/rdpgfx.h>
#include <freerdp/codec/color.h>
#include <freerdp/constants.h>
#include <freerdp/gdi/gdi.h>
#include <freerdp/settings.h>
#include <freerdp/update.h>

#define TAG "NexRdpBridge"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

#define BRIDGE_CLASS "com/nexcontrol/protocol/freerdp/NexRdpBridge"

/* Codecs seen in screen updates (what the server actually sends, not what the client offered). */
#define NEX_SEEN_BITMAP_RAW (1u << 0)
#define NEX_SEEN_BITMAP_INTERLEAVED (1u << 1)
#define NEX_SEEN_BITMAP_PLANAR (1u << 2)
#define NEX_SEEN_SURFACE_REMOTEFX (1u << 3)
#define NEX_SEEN_SURFACE_NSCODEC (1u << 4)
#define NEX_SEEN_SURFACE_RAW (1u << 5)
#define NEX_SEEN_GFX_SHIFT 16 /* bit 16 + RDPGFX_CODECID_* (0x00..0x0F) */

/* nativeUpload results besides "pixels uploaded". */
#define NEX_UPLOAD_NOT_READY (-1) /* no framebuffer (connecting, disconnecting) */
#define NEX_UPLOAD_RESIZED (-2)   /* the framebuffer size differs from the texture: reallocate, upload all */

typedef struct nex_target
{
	freerdp* instance;
	int enabled;
	pthread_mutex_t lock;
	BYTE* staging; /* contiguous copy of a dirty rectangle for glTexSubImage2D */
	size_t stagingSize;
	pBitmapUpdate origBitmapUpdate;
	pSurfaceBits origSurfaceBits;
	pcRdpgfxSurfaceCommand origGfxSurfaceCommand;
	uint32_t codecsSeen;
	struct nex_target* next;
} nex_target;

static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static nex_target* g_targets = NULL;
static JavaVM* g_vm = NULL;
static jclass g_bridgeClass = NULL;
static jmethodID g_onRetry = NULL;

/* The wrapped handlers are FreeRDP's GDI functions, the same for every instance: kept as a fallback for
 * updates that arrive while an instance is being forgotten. */
static pBitmapUpdate g_origBitmapUpdate = NULL;
static pSurfaceBits g_origSurfaceBits = NULL;
static pcRdpgfxSurfaceCommand g_origGfxSurfaceCommand = NULL;

static nex_target* find_target(freerdp* instance, int create)
{
	pthread_mutex_lock(&g_lock);
	nex_target* t = g_targets;
	while (t && t->instance != instance)
		t = t->next;
	if (!t && create)
	{
		t = calloc(1, sizeof(nex_target));
		if (t)
		{
			t->instance = instance;
			pthread_mutex_init(&t->lock, NULL);
			t->next = g_targets;
			g_targets = t;
		}
	}
	pthread_mutex_unlock(&g_lock);
	return t;
}

static int32_t clamp_i32(int32_t v, int32_t lo, int32_t hi)
{
	return v < lo ? lo : (v > hi ? hi : v);
}

/* ---- Codec probe ---- */

static void nex_mark_codec(rdpContext* context, uint32_t bits)
{
	nex_target* t = (context && context->instance) ? find_target(context->instance, 0) : NULL;
	if (t)
		__atomic_fetch_or(&t->codecsSeen, bits, __ATOMIC_RELAXED);
}

static BOOL nex_bitmap_update(rdpContext* context, const BITMAP_UPDATE* bitmap)
{
	if (bitmap && bitmap->number > 0 && bitmap->rectangles)
	{
		const BITMAP_DATA* r = &bitmap->rectangles[0];
		nex_mark_codec(context, !r->compressed          ? NEX_SEEN_BITMAP_RAW
		                        : r->bitsPerPixel == 32 ? NEX_SEEN_BITMAP_PLANAR
		                                                : NEX_SEEN_BITMAP_INTERLEAVED);
	}
	nex_target* t = (context && context->instance) ? find_target(context->instance, 0) : NULL;
	pBitmapUpdate orig = (t && t->origBitmapUpdate) ? t->origBitmapUpdate : g_origBitmapUpdate;
	return orig ? orig(context, bitmap) : TRUE;
}

static BOOL nex_surface_bits(rdpContext* context, const SURFACE_BITS_COMMAND* cmd)
{
	if (cmd)
	{
		switch (cmd->bmp.codecID)
		{
			case RDP_CODEC_ID_REMOTEFX:
			case RDP_CODEC_ID_IMAGE_REMOTEFX:
				nex_mark_codec(context, NEX_SEEN_SURFACE_REMOTEFX);
				break;
			case RDP_CODEC_ID_NSCODEC:
				nex_mark_codec(context, NEX_SEEN_SURFACE_NSCODEC);
				break;
			default:
				nex_mark_codec(context, NEX_SEEN_SURFACE_RAW);
				break;
		}
	}
	nex_target* t = (context && context->instance) ? find_target(context->instance, 0) : NULL;
	pSurfaceBits orig = (t && t->origSurfaceBits) ? t->origSurfaceBits : g_origSurfaceBits;
	return orig ? orig(context, cmd) : TRUE;
}

static UINT nex_gfx_surface_command(RdpgfxClientContext* gfx, const RDPGFX_SURFACE_COMMAND* cmd)
{
	rdpGdi* gdi = gfx ? (rdpGdi*)gfx->custom : NULL;
	rdpContext* context = gdi ? gdi->context : NULL;
	if (cmd && cmd->codecId < 16)
		nex_mark_codec(context, 1u << (NEX_SEEN_GFX_SHIFT + cmd->codecId));
	nex_target* t = (context && context->instance) ? find_target(context->instance, 0) : NULL;
	pcRdpgfxSurfaceCommand orig =
	    (t && t->origGfxSurfaceCommand) ? t->origGfxSurfaceCommand : g_origGfxSurfaceCommand;
	return orig ? orig(gfx, cmd) : CHANNEL_RC_OK;
}

/*
 * Wraps FreeRDP's update handlers to record which codecs arrive. Called after post-connect (FreeRDP's thread)
 * and again from the stats poll, which also picks up the graphics pipeline once its channel is open (and after
 * an auto-reconnect recreated it). Swapping a function pointer is a single atomic store, and the original is
 * stored before the swap, so FreeRDP's thread always calls a valid handler.
 */
static void nex_install_probe(nex_target* t, freerdp* inst)
{
	rdpContext* context = inst->context;
	if (!context)
		return;
	rdpUpdate* update = context->update;
	if (update)
	{
		if (update->BitmapUpdate && update->BitmapUpdate != nex_bitmap_update)
		{
			t->origBitmapUpdate = update->BitmapUpdate;
			if (!g_origBitmapUpdate)
				g_origBitmapUpdate = update->BitmapUpdate;
			__atomic_store_n(&update->BitmapUpdate, nex_bitmap_update, __ATOMIC_RELEASE);
		}
		if (update->SurfaceBits && update->SurfaceBits != nex_surface_bits)
		{
			t->origSurfaceBits = update->SurfaceBits;
			if (!g_origSurfaceBits)
				g_origSurfaceBits = update->SurfaceBits;
			__atomic_store_n(&update->SurfaceBits, nex_surface_bits, __ATOMIC_RELEASE);
		}
	}
	RdpgfxClientContext* gfx = context->gdi ? context->gdi->gfx : NULL;
	if (gfx && gfx->SurfaceCommand && gfx->SurfaceCommand != nex_gfx_surface_command)
	{
		t->origGfxSurfaceCommand = gfx->SurfaceCommand;
		if (!g_origGfxSurfaceCommand)
			g_origGfxSurfaceCommand = gfx->SurfaceCommand;
		__atomic_store_n(&gfx->SurfaceCommand, nex_gfx_surface_command, __ATOMIC_RELEASE);
	}
}

/* ---- Auto-reconnect hook ---- */

/* FreeRDP calls this before each auto-reconnect attempt; the delay (ms) comes from Kotlin. */
static SSIZE_T nex_retry_dialog(freerdp* instance, const char* what, size_t current, void* userarg)
{
	(void)what;
	(void)userarg;
	if (!g_vm || !g_bridgeClass || !g_onRetry)
		return 5000;
	JNIEnv* env = NULL;
	int attached = 0;
	if ((*g_vm)->GetEnv(g_vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK)
	{
		if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK)
			return 5000;
		attached = 1;
	}
	jlong delay = (*env)->CallStaticLongMethod(env, g_bridgeClass, g_onRetry, (jlong)(intptr_t)instance,
	                                           (jlong)current);
	if ((*env)->ExceptionCheck(env))
	{
		(*env)->ExceptionClear(env);
		delay = 5000;
	}
	if (attached)
		(*g_vm)->DetachCurrentThread(g_vm);
	return (SSIZE_T)delay;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved)
{
	(void)reserved;
	JNIEnv* env = NULL;
	if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK)
		return -1;
	g_vm = vm;
	jclass cls = (*env)->FindClass(env, BRIDGE_CLASS);
	if (!cls)
		return -1;
	g_bridgeClass = (*env)->NewGlobalRef(env, cls);
	g_onRetry = (*env)->GetStaticMethodID(env, cls, "onRetry", "(JJ)J");
	if (!g_onRetry)
	{
		(*env)->ExceptionClear(env);
		LOGW("onRetry callback missing");
	}
	return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL Java_com_nexcontrol_protocol_freerdp_NexRdpBridge_nativeInstallHooks(JNIEnv* env, jclass cls,
                                                                                           jlong instance)
{
	(void)env;
	(void)cls;
	freerdp* inst = (freerdp*)(intptr_t)instance;
	if (inst)
		inst->RetryDialog = nex_retry_dialog;
}

/* Enabled while FreeRDP's GDI exists (after post-connect, until post-disconnect). Waits for a running upload. */
JNIEXPORT void JNICALL Java_com_nexcontrol_protocol_freerdp_NexRdpBridge_nativeSetEnabled(JNIEnv* env, jclass cls,
                                                                                         jlong instance,
                                                                                         jboolean enabled)
{
	(void)env;
	(void)cls;
	nex_target* t = find_target((freerdp*)(intptr_t)instance, 1);
	if (!t)
		return;
	pthread_mutex_lock(&t->lock);
	t->enabled = enabled ? 1 : 0;
	pthread_mutex_unlock(&t->lock);
}

JNIEXPORT void JNICALL Java_com_nexcontrol_protocol_freerdp_NexRdpBridge_nativeForget(JNIEnv* env, jclass cls,
                                                                                     jlong instance)
{
	(void)env;
	(void)cls;
	freerdp* inst = (freerdp*)(intptr_t)instance;
	pthread_mutex_lock(&g_lock);
	nex_target** link = &g_targets;
	nex_target* t = NULL;
	while (*link)
	{
		if ((*link)->instance == inst)
		{
			t = *link;
			*link = t->next;
			break;
		}
		link = &(*link)->next;
	}
	pthread_mutex_unlock(&g_lock);
	if (!t)
		return;
	pthread_mutex_lock(&t->lock);
	t->enabled = 0;
	free(t->staging);
	t->staging = NULL;
	t->stagingSize = 0;
	pthread_mutex_unlock(&t->lock);
	pthread_mutex_destroy(&t->lock);
	free(t);
}

/* ---- Rendering ---- */

/*
 * out[0] = framebuffer width, out[1] = height, out[2] = 1 when its bytes are B,G,R order (swap in the shader).
 * Returns false when there is no framebuffer yet.
 */
JNIEXPORT jboolean JNICALL Java_com_nexcontrol_protocol_freerdp_NexRdpBridge_nativeFrameInfo(JNIEnv* env, jclass cls,
                                                                                           jlong instance,
                                                                                           jintArray out)
{
	(void)cls;
	freerdp* inst = (freerdp*)(intptr_t)instance;
	nex_target* t = inst ? find_target(inst, 0) : NULL;
	if (!t || !out || (*env)->GetArrayLength(env, out) < 3)
		return JNI_FALSE;
	jint values[3] = { 0, 0, 0 };
	jboolean ok = JNI_FALSE;
	pthread_mutex_lock(&t->lock);
	if (t->enabled && inst->context && inst->context->gdi && inst->context->update)
	{
		rdpGdi* gdi = inst->context->gdi;
		rdp_update_lock(inst->context->update);
		if (gdi->primary_buffer && gdi->width > 0 && gdi->height > 0)
		{
			values[0] = gdi->width;
			values[1] = gdi->height;
			values[2] = (gdi->dstFormat == PIXEL_FORMAT_BGRX32 || gdi->dstFormat == PIXEL_FORMAT_BGRA32) ? 1 : 0;
			ok = JNI_TRUE;
		}
		rdp_update_unlock(inst->context->update);
	}
	pthread_mutex_unlock(&t->lock);
	if (ok)
		(*env)->SetIntArrayRegion(env, out, 0, 3, values);
	return ok;
}

/*
 * Uploads the dirty rectangle (desktop pixels) of the framebuffer into the bound GL_TEXTURE_2D, which must be
 * texWidth x texHeight RGBA. The rectangle is first copied into a contiguous staging buffer while FreeRDP's update
 * lock is held (a fast memcpy of only the changed pixels); the GL upload happens after the lock is released, so
 * FreeRDP never waits for the GPU driver. The contiguous copy also avoids GL_UNPACK_ROW_LENGTH, which OpenGL ES 2
 * lacks and some GL translators (the Android emulator's) mishandle.
 * Returns the pixels uploaded, 0 when there was nothing to upload, NEX_UPLOAD_NOT_READY or NEX_UPLOAD_RESIZED.
 */
JNIEXPORT jint JNICALL Java_com_nexcontrol_protocol_freerdp_NexRdpBridge_nativeUpload(JNIEnv* env, jclass cls,
                                                                                    jlong instance, jint x, jint y,
                                                                                    jint w, jint h, jint texWidth,
                                                                                    jint texHeight)
{
	(void)env;
	(void)cls;
	freerdp* inst = (freerdp*)(intptr_t)instance;
	nex_target* t = inst ? find_target(inst, 0) : NULL;
	if (!t)
		return NEX_UPLOAD_NOT_READY;
	jint result = NEX_UPLOAD_NOT_READY;
	pthread_mutex_lock(&t->lock);
	if (!t->enabled || !inst->context || !inst->context->gdi || !inst->context->update)
		goto out;

	rdpUpdate* update = inst->context->update;
	rdpGdi* gdi = inst->context->gdi;
	rdp_update_lock(update);
	if (!gdi->primary_buffer || gdi->width <= 0 || gdi->height <= 0)
		goto unlock;
	const int32_t dw = gdi->width;
	const int32_t dh = gdi->height;
	if (dw != texWidth || dh != texHeight)
	{
		result = NEX_UPLOAD_RESIZED;
		goto unlock;
	}
	const int32_t left = clamp_i32(x, 0, dw);
	const int32_t top = clamp_i32(y, 0, dh);
	const int32_t right = clamp_i32(x + w, 0, dw);
	const int32_t bottom = clamp_i32(y + h, 0, dh);
	if (right <= left || bottom <= top)
	{
		result = 0;
		goto unlock;
	}
	const uint32_t stride = gdi->stride;
	const BYTE* base = gdi->primary_buffer;
	const int32_t cw = right - left;
	const int32_t ch = bottom - top;
	const size_t rowBytes = (size_t)cw * 4;
	const size_t needed = rowBytes * (size_t)ch;
	if (needed > t->stagingSize)
	{
		BYTE* grown = realloc(t->staging, needed);
		if (!grown)
			goto unlock;
		t->staging = grown;
		t->stagingSize = needed;
	}
	if (left == 0 && stride == rowBytes)
	{
		memcpy(t->staging, base + (size_t)top * stride, needed);
	}
	else
	{
		for (int32_t row = 0; row < ch; row++)
			memcpy(t->staging + (size_t)row * rowBytes, base + (size_t)(top + row) * stride + (size_t)left * 4,
			       rowBytes);
	}
	rdp_update_unlock(update);
	/* The target lock stays held: it keeps the staging buffer alive and nativeSetEnabled waits for us. */
	glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
	glTexSubImage2D(GL_TEXTURE_2D, 0, left, top, cw, ch, GL_RGBA, GL_UNSIGNED_BYTE, t->staging);
	result = cw * ch;
	goto out;
unlock:
	rdp_update_unlock(update);
out:
	pthread_mutex_unlock(&t->lock);
	return result;
}

/* ---- Statistics ---- */

/* Starts recording which codecs the server sends (called from the post-connect callback, FreeRDP's thread). */
JNIEXPORT void JNICALL Java_com_nexcontrol_protocol_freerdp_NexRdpBridge_nativeInstallCodecProbe(JNIEnv* env, jclass cls,
                                                                                               jlong instance)
{
	(void)env;
	(void)cls;
	freerdp* inst = (freerdp*)(intptr_t)instance;
	nex_target* t = inst ? find_target(inst, 1) : NULL;
	if (t)
		nex_install_probe(t, inst);
}

/* out[0] average RTT ms, out[1] base RTT ms, out[2] bandwidth kbit/s (server auto-detect, 0 = unknown),
 * out[3] NEX_SEEN_* bits of the codecs that arrived since the previous call. */
JNIEXPORT jboolean JNICALL Java_com_nexcontrol_protocol_freerdp_NexRdpBridge_nativeStats(JNIEnv* env, jclass cls,
                                                                                       jlong instance,
                                                                                       jintArray out)
{
	(void)cls;
	freerdp* inst = (freerdp*)(intptr_t)instance;
	if (!inst || !inst->context || !out || (*env)->GetArrayLength(env, out) < 4)
		return JNI_FALSE;
	jint values[4] = { 0, 0, 0, 0 };
	rdpAutoDetect* ad = inst->context->autodetect;
	if (ad)
	{
		values[0] = (jint)ad->netCharAverageRTT;
		values[1] = (jint)ad->netCharBaseRTT;
		values[2] = (jint)ad->netCharBandwidth;
	}
	nex_target* t = find_target(inst, 0);
	if (t)
	{
		nex_install_probe(t, inst);
		values[3] = (jint)__atomic_exchange_n(&t->codecsSeen, 0u, __ATOMIC_RELAXED);
	}
	(*env)->SetIntArrayRegion(env, out, 0, 4, values);
	return JNI_TRUE;
}
