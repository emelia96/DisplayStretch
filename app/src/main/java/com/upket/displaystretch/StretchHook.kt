package com.upket.displaystretch

import android.graphics.Rect
import android.view.SurfaceControl
import java.util.Collections
import java.util.WeakHashMap
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * Bình thường, khi độ phân giải logic (wm size) khác tỉ lệ với tấm màn,
 * LogicalDisplay.configureDisplayLocked() tính một displayRect giữ nguyên tỉ lệ
 * (thêm viền đen) rồi gọi DisplayDevice.setProjectionLocked(...).
 *
 * Module ép displayRect thành toàn bộ tấm màn, nên hình được kéo đầy màn.
 * DisplayDevice dùng chính displayRect này để tạo viewport cho cảm ứng,
 * nên tọa độ chạm vẫn khớp.
 *
 * Có ba cách hook, thử lần lượt:
 *  A. Chặn DisplayDevice.setProjectionLocked và đổi tham số displayRect.
 *     Chạy được trên Android cũ (đã xác nhận trên Android 10).
 *  C. Trên Android mới, services.jar được R8 tối ưu nên setProjectionLocked bị
 *     gộp vào nơi gọi và không còn để hook. Khi đó chặn lệnh ở tầng dưới:
 *     SurfaceControl.Transaction.setDisplayProjection (nằm trong framework.jar,
 *     không bị R8 gộp). Hàm khởi tạo của DisplayDevice được hook để biết
 *     token nào thuộc thiết bị nào.
 *  B. Dự phòng cuối: chạy sau LogicalDisplay.configureDisplayLocked.
 */
class StretchHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != "android") return

        val deviceCls = XposedHelpers.findClassIfExists(DEVICE_CLASS, lpparam.classLoader)
        if (deviceCls == null) {
            log("Không tìm thấy lớp DisplayDevice, module không hoạt động")
            return
        }

        // Cách A
        val a = XposedBridge.hookAllMethods(deviceCls, "setProjectionLocked", ProjectionHook())
        log("Cách A: đã hook ${a.size} phương thức setProjectionLocked")
        if (a.isNotEmpty()) return
        dumpMethods(deviceCls)

        // Cách C
        val devices: MutableSet<Any> =
            Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
        val ctors = XposedBridge.hookAllConstructors(deviceCls, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    devices.add(param.thisObject)
                } catch (t: Throwable) {
                    log("Lỗi khi ghi nhận DisplayDevice: $t")
                }
            }
        })
        val c = if (ctors.isEmpty()) emptySet() else XposedBridge.hookAllMethods(
            SurfaceControl.Transaction::class.java, "setDisplayProjection", TransactionHook(devices)
        )
        log("Cách C: đã hook ${ctors.size} hàm khởi tạo DisplayDevice, " +
            "${c.size} phương thức setDisplayProjection")
        if (c.isNotEmpty()) return

        // Cách B
        val logicalCls = XposedHelpers.findClassIfExists(LOGICAL_CLASS, lpparam.classLoader)
        if (logicalCls == null) {
            log("Không tìm thấy lớp LogicalDisplay, module không hoạt động")
            return
        }
        val b = XposedBridge.hookAllMethods(
            logicalCls, "configureDisplayLocked", ConfigureHook(deviceCls)
        )
        log("Cách B: đã hook ${b.size} phương thức configureDisplayLocked")
        if (b.isEmpty()) {
            dumpMethods(logicalCls)
            log("Không cách nào hook được. Hãy gửi các dòng log DisplayStretch ở trên.")
        }
    }

    /** Cách A: đổi tham số displayRect trước khi setProjectionLocked chạy. */
    private class ProjectionHook : XC_MethodHook() {
        private var lastLogged: String? = null

        override fun beforeHookedMethod(param: MethodHookParam) {
            // Tuyệt đối không để lỗi lọt ra ngoài: đây là system_server.
            try {
                val args = param.args ?: return
                // Tìm tham số theo kiểu thay vì vị trí cố định, phòng khi hãng đổi chữ ký.
                val rectIndexes = args.indices.filter { args[it] is Rect }
                if (rectIndexes.size < 2) return
                val index = rectIndexes[1]
                val displayRect = args[index] as Rect
                val orientation = args.firstOrNull { it is Int } as? Int ?: 0

                val full = fullRect(param.thisObject, orientation) ?: return
                if (displayRect == full) return
                param.args[index] = full

                val msg = "A: kéo đầy màn $displayRect -> $full (orientation=$orientation)"
                if (msg != lastLogged) {
                    lastLogged = msg
                    log(msg)
                }
            } catch (t: Throwable) {
                log("Lỗi trong hook A: $t")
            }
        }
    }

    /**
     * Cách C: chặn SurfaceControl.Transaction.setDisplayProjection(token, orientation,
     * layerStackRect, displayRect) trong system_server.
     */
    private class TransactionHook(private val devices: MutableSet<Any>) : XC_MethodHook() {
        private var lastLogged: String? = null
        private var errorLogged = false

        override fun beforeHookedMethod(param: MethodHookParam) {
            try {
                val args = param.args ?: return
                val token = args.getOrNull(0) ?: return
                val rectIndexes = args.indices.filter { args[it] is Rect }
                if (rectIndexes.size < 2) return
                val index = rectIndexes[1]
                val displayRect = args[index] as Rect
                val orientation = args.firstOrNull { it is Int } as? Int ?: 0

                val device = findDevice(token) ?: return
                val full = fullRect(device, orientation) ?: return
                if (displayRect == full) return

                // Trong setProjectionLocked (đã bị gộp), mCurrentDisplayRect được gán
                // ngay trước lệnh này. Sửa nó để viewport cảm ứng cũng dùng khung mới.
                (XposedHelpers.getObjectField(device, "mCurrentDisplayRect") as? Rect)?.set(full)
                param.args[index] = full

                val msg = "C: kéo đầy màn $displayRect -> $full (orientation=$orientation)"
                if (msg != lastLogged) {
                    lastLogged = msg
                    log(msg)
                }
            } catch (t: Throwable) {
                if (!errorLogged) {
                    errorLogged = true
                    log("Lỗi trong hook C: ${android.util.Log.getStackTraceString(t)}")
                }
            }
        }

        private fun findDevice(token: Any): Any? {
            val snapshot = synchronized(devices) { devices.toList() }
            return snapshot.firstOrNull {
                XposedHelpers.getObjectField(it, "mDisplayToken") === token
            }
        }
    }

    /** Cách B: sau khi configureDisplayLocked chạy xong, ghi đè khung hiển thị. */
    private class ConfigureHook(private val deviceCls: Class<*>) : XC_MethodHook() {
        private var lastLogged: String? = null
        private var errorLogged = false

        override fun afterHookedMethod(param: MethodHookParam) {
            try {
                val args = param.args ?: return
                val transaction = args.firstOrNull { it is SurfaceControl.Transaction } ?: return
                val device = args.firstOrNull { it != null && deviceCls.isInstance(it) } ?: return

                val orientation = XposedHelpers.getIntField(device, "mCurrentOrientation")
                if (orientation < 0) return // chưa được cấu hình lần nào
                val layerStackRect =
                    XposedHelpers.getObjectField(device, "mCurrentLayerStackRect") as? Rect ?: return
                val current =
                    XposedHelpers.getObjectField(device, "mCurrentDisplayRect") as? Rect ?: return

                val full = fullRect(device, orientation) ?: return
                if (current == full) return
                val before = Rect(current)

                // mCurrentDisplayRect là bản sao riêng của DisplayDevice; sửa tại chỗ để
                // viewport cảm ứng (populateViewportLocked) cũng dùng khung mới.
                current.set(full)

                val token = try {
                    XposedHelpers.callMethod(device, "getDisplayTokenLocked")
                } catch (e: Throwable) {
                    XposedHelpers.getObjectField(device, "mDisplayToken")
                }
                XposedHelpers.callMethod(
                    transaction, "setDisplayProjection", token, orientation, layerStackRect, full
                )

                val msg = "B: kéo đầy màn $before -> $full (orientation=$orientation)"
                if (msg != lastLogged) {
                    lastLogged = msg
                    log(msg)
                }
            } catch (t: Throwable) {
                // Hàm này chạy rất thường xuyên, chỉ ghi lỗi một lần để khỏi tràn log.
                if (!errorLogged) {
                    errorLogged = true
                    log("Lỗi trong hook B: ${android.util.Log.getStackTraceString(t)}")
                }
            }
        }
    }

    companion object {
        private const val TAG = "DisplayStretch"
        private const val DEVICE_CLASS = "com.android.server.display.DisplayDevice"
        private const val LOGICAL_CLASS = "com.android.server.display.LogicalDisplay"
        private const val TYPE_INTERNAL = 1 // Display.TYPE_INTERNAL
        private const val ROTATION_90 = 1
        private const val ROTATION_270 = 3

        fun log(msg: String) = XposedBridge.log("$TAG: $msg")

        /** Toàn bộ tấm màn theo hướng xoay hiện tại; null nếu không phải màn hình gắn sẵn. */
        fun fullRect(device: Any, orientation: Int): Rect? {
            val info = XposedHelpers.callMethod(device, "getDisplayDeviceInfoLocked") ?: return null
            if (XposedHelpers.getIntField(info, "type") != TYPE_INTERNAL) return null

            var w = XposedHelpers.getIntField(info, "width")
            var h = XposedHelpers.getIntField(info, "height")
            if (orientation == ROTATION_90 || orientation == ROTATION_270) {
                val tmp = w
                w = h
                h = tmp
            }
            return if (w > 0 && h > 0) Rect(0, 0, w, h) else null
        }

        /** Ghi danh sách phương thức của lớp ra log để chẩn đoán khi không hook được. */
        fun dumpMethods(cls: Class<*>) {
            try {
                val names = cls.declaredMethods.map { it.name }.distinct().sorted()
                log("${cls.simpleName} có ${names.size} phương thức:")
                names.chunked(15).forEach { log("  " + it.joinToString(", ")) }
            } catch (t: Throwable) {
                log("Không liệt kê được phương thức của ${cls.simpleName}: $t")
            }
        }
    }
}
