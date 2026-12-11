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
 * Normally, when the logical resolution (wm size) has a different aspect ratio than the panel,
 * LogicalDisplay.configureDisplayLocked() computes a displayRect that keeps the aspect ratio
 * (adding black bars) and then calls DisplayDevice.setProjectionLocked(...).
 *
 * This module forces displayRect to cover the whole panel, so the picture is stretched to fill it.
 * DisplayDevice uses this same displayRect to build the touch viewport,
 * so touch coordinates still line up.
 *
 * There are three hook methods, tried in order:
 *  A. Intercept DisplayDevice.setProjectionLocked and replace the displayRect argument.
 *     Works on older Android (confirmed on Android 10).
 *  C. On newer Android, services.jar is optimized by R8, so setProjectionLocked gets
 *     inlined into its callers and can no longer be hooked. In that case, intercept the
 *     call at the lower level: SurfaceControl.Transaction.setDisplayProjection (in framework.jar,
 *     not inlined by R8). The DisplayDevice constructor is hooked to know which token
 *     belongs to which device.
 *  B. Last resort: run after LogicalDisplay.configureDisplayLocked.
 */
class StretchHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != "android") return

        val deviceCls = XposedHelpers.findClassIfExists(DEVICE_CLASS, lpparam.classLoader)
        if (deviceCls == null) {
            log("DisplayDevice class not found, module is inactive")
            return
        }

        // Method A
        val a = XposedBridge.hookAllMethods(deviceCls, "setProjectionLocked", ProjectionHook())
        log("Method A: hooked ${a.size} setProjectionLocked method(s)")
        if (a.isNotEmpty()) return
        dumpMethods(deviceCls)

        // Method C
        val devices: MutableSet<Any> =
            Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
        val ctors = XposedBridge.hookAllConstructors(deviceCls, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    devices.add(param.thisObject)
                } catch (t: Throwable) {
                    log("Error while registering DisplayDevice: $t")
                }
            }
        })
        val c = if (ctors.isEmpty()) emptySet() else XposedBridge.hookAllMethods(
            SurfaceControl.Transaction::class.java, "setDisplayProjection", TransactionHook(devices)
        )
        log("Method C: hooked ${ctors.size} DisplayDevice constructor(s), " +
            "${c.size} setDisplayProjection method(s)")
        if (c.isNotEmpty()) return

        // Method B
        val logicalCls = XposedHelpers.findClassIfExists(LOGICAL_CLASS, lpparam.classLoader)
        if (logicalCls == null) {
            log("LogicalDisplay class not found, module is inactive")
            return
        }
        val b = XposedBridge.hookAllMethods(
            logicalCls, "configureDisplayLocked", ConfigureHook(deviceCls)
        )
        log("Method B: hooked ${b.size} configureDisplayLocked method(s)")
        if (b.isEmpty()) {
            dumpMethods(logicalCls)
            log("No hook method worked. Please send the DisplayStretch log lines above.")
        }
    }

    /** Method A: replace the displayRect argument before setProjectionLocked runs. */
    private class ProjectionHook : XC_MethodHook() {
        private var lastLogged: String? = null

        override fun beforeHookedMethod(param: MethodHookParam) {
            // Never let an error escape: this is system_server.
            try {
                val args = param.args ?: return
                // Find arguments by type instead of fixed position, in case a vendor changes the signature.
                val rectIndexes = args.indices.filter { args[it] is Rect }
                if (rectIndexes.size < 2) return
                val index = rectIndexes[1]
                val displayRect = args[index] as Rect
                val orientation = args.firstOrNull { it is Int } as? Int ?: 0

                val full = fullRect(param.thisObject, orientation) ?: return
                if (displayRect == full) return
                param.args[index] = full

                val msg = "A: stretched to full screen $displayRect -> $full (orientation=$orientation)"
                if (msg != lastLogged) {
                    lastLogged = msg
                    log(msg)
                }
            } catch (t: Throwable) {
                log("Error in hook A: $t")
            }
        }
    }

    /**
     * Method C: intercept SurfaceControl.Transaction.setDisplayProjection(token, orientation,
     * layerStackRect, displayRect) in system_server.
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

                // In setProjectionLocked (which was inlined), mCurrentDisplayRect is assigned
                // right before this call. Update it so the touch viewport also uses the new frame.
                (XposedHelpers.getObjectField(device, "mCurrentDisplayRect") as? Rect)?.set(full)
                param.args[index] = full

                val msg = "C: stretched to full screen $displayRect -> $full (orientation=$orientation)"
                if (msg != lastLogged) {
                    lastLogged = msg
                    log(msg)
                }
            } catch (t: Throwable) {
                if (!errorLogged) {
                    errorLogged = true
                    log("Error in hook C: ${android.util.Log.getStackTraceString(t)}")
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

    /** Method B: after configureDisplayLocked finishes, overwrite the display frame. */
    private class ConfigureHook(private val deviceCls: Class<*>) : XC_MethodHook() {
        private var lastLogged: String? = null
        private var errorLogged = false

        override fun afterHookedMethod(param: MethodHookParam) {
            try {
                val args = param.args ?: return
                val transaction = args.firstOrNull { it is SurfaceControl.Transaction } ?: return
                val device = args.firstOrNull { it != null && deviceCls.isInstance(it) } ?: return

                val orientation = XposedHelpers.getIntField(device, "mCurrentOrientation")
                if (orientation < 0) return // not configured yet
                val layerStackRect =
                    XposedHelpers.getObjectField(device, "mCurrentLayerStackRect") as? Rect ?: return
                val current =
                    XposedHelpers.getObjectField(device, "mCurrentDisplayRect") as? Rect ?: return

                val full = fullRect(device, orientation) ?: return
                if (current == full) return
                val before = Rect(current)

                // mCurrentDisplayRect is DisplayDevice's own copy; modify it in place so the
                // touch viewport (populateViewportLocked) also uses the new frame.
                current.set(full)

                val token = try {
                    XposedHelpers.callMethod(device, "getDisplayTokenLocked")
                } catch (e: Throwable) {
                    XposedHelpers.getObjectField(device, "mDisplayToken")
                }
                XposedHelpers.callMethod(
                    transaction, "setDisplayProjection", token, orientation, layerStackRect, full
                )

                val msg = "B: stretched to full screen $before -> $full (orientation=$orientation)"
                if (msg != lastLogged) {
                    lastLogged = msg
                    log(msg)
                }
            } catch (t: Throwable) {
                // This runs very often, so only log the error once to avoid flooding the log.
                if (!errorLogged) {
                    errorLogged = true
                    log("Error in hook B: ${android.util.Log.getStackTraceString(t)}")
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

        /** The whole panel in the current rotation; null if this is not the built-in display. */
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

        /** Write the class's method list to the log for diagnosis when hooking fails. */
        fun dumpMethods(cls: Class<*>) {
            try {
                val names = cls.declaredMethods.map { it.name }.distinct().sorted()
                log("${cls.simpleName} has ${names.size} methods:")
                names.chunked(15).forEach { log("  " + it.joinToString(", ")) }
            } catch (t: Throwable) {
                log("Could not list methods of ${cls.simpleName}: $t")
            }
        }
    }
}
