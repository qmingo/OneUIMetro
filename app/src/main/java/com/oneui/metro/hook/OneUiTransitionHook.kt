package com.oneui.metro.hook

import android.content.Intent
import android.view.View
import com.oneui.metro.ui.MetroHomeOverlay
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

/**
 * 深度融合三星 One UI Home (HoneySpace) 原生过渡动画引擎：
 * 应用退出（手势上滑回桌面 / Home 键 / 侧滑返回）时，劫持 FindClosingTarget 与 PlayerImpl，
 * 让系统原生 120Hz 物理弹簧引擎将应用窗口精准缩回当前屏幕上对应的 Metro 磁贴矩形，
 * 并同步把落位圆角收敛为 0dp 锐利直角、隐藏原生圆形图标叠加层。
 */
object OneUiTransitionHook {

    private const val CLS_FIND_CLOSING_TARGET = "com.honeyspace.transition.anim.floating.FindClosingTarget"
    private const val CLS_FIND_CLOSING_TARGET_DATA = "com.honeyspace.transition.anim.floating.entity.FindClosingTargetData"
    private const val CLS_PLAYER_IMPL = "com.honeyspace.transition.anim.floating.PlayerImpl"

    fun install(
        classLoader: ClassLoader,
        activeOverlayProvider: () -> MetroHomeOverlay?
    ) {
        hookFindClosingTarget(classLoader, activeOverlayProvider)
        hookPlayerImpl(classLoader, activeOverlayProvider)
    }

    private fun isMetroClosingTarget(view: View?): Boolean {
        if (view == null) return false
        return view.getTag(MetroHomeOverlay.METRO_CLOSING_TARGET_TAG_KEY) == true
    }

    private fun hookFindClosingTarget(
        classLoader: ClassLoader,
        activeOverlayProvider: () -> MetroHomeOverlay?
    ) {
        val findCls = runCatching {
            XposedHelpers.findClass(CLS_FIND_CLOSING_TARGET, classLoader)
        }.getOrNull() ?: return

        val dataCls = runCatching {
            XposedHelpers.findClass(CLS_FIND_CLOSING_TARGET_DATA, classLoader)
        }.getOrNull()

        // 1. 放行我们打标的 Metro 磁贴 View（原方法仅放行 AnimatableIconView / AnimatableCustomView / WidgetContainer）
        runCatching {
            XposedBridge.hookAllMethods(findCls, "isValidView", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.args.firstOrNull() as? View ?: return
                    if (isMetroClosingTarget(view)) {
                        param.result = view.isAttachedToWindow && view.width > 0 && view.height > 0
                    }
                }
            })
        }

        // 2. 拦截 FindClosingTarget.find(...)，将目标替换为当前屏幕可见的对应 Metro 磁贴
        runCatching {
            XposedBridge.hookAllMethods(findCls, "find", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val overlay = activeOverlayProvider() ?: return
                    if (overlay.visibility != View.VISIBLE || !overlay.isAttachedToWindow) return

                    val originalData = param.result
                    val pkg = extractClosingPackage(param.thisObject, param.args, originalData) ?: return
                    val tileView = overlay.findClosingTileView(pkg) ?: return

                    // 更新 FindClosingTarget 内部缓存字段
                    runCatching {
                        XposedHelpers.setObjectField(param.thisObject, "targetView", tileView)
                        XposedHelpers.setBooleanField(param.thisObject, "useCurrentDrawable", false)
                    }

                    // 替换返回的 FindClosingTargetData 中的 targetView
                    if (originalData != null && dataCls != null && dataCls.isInstance(originalData)) {
                        val patched = runCatching {
                            val intent = XposedHelpers.getObjectField(originalData, "intent")
                            val user = XposedHelpers.getObjectField(originalData, "user")
                            val cookie = XposedHelpers.getIntField(originalData, "launchCookie")
                            XposedHelpers.newInstance(dataCls, intent, user, tileView, cookie, false)
                        }.getOrNull()
                        if (patched != null) {
                            param.result = patched
                        } else {
                            runCatching {
                                XposedHelpers.setObjectField(originalData, "targetView", tileView)
                                XposedHelpers.setBooleanField(originalData, "useCurrentDrawable", false)
                            }
                        }
                    }
                }
            })
            XposedBridge.log("[OneUIMetro] Hooked FindClosingTarget for native tile closing animation.")
        }.onFailure { err ->
            XposedBridge.log("[OneUIMetro] Hook FindClosingTarget failed: ${err.message}")
        }
    }

    private fun hookPlayerImpl(
        classLoader: ClassLoader,
        activeOverlayProvider: () -> MetroHomeOverlay?
    ) {
        val playerCls = runCatching {
            XposedHelpers.findClass(CLS_PLAYER_IMPL, classLoader)
        }.getOrNull() ?: return

        // 1. 窗口缩回 Metro 磁贴时，将终点圆角收敛至 0f（WP7/WP8/Win8 锐利直角）
        runCatching {
            XposedBridge.hookAllMethods(playerCls, "setupCornerRadius", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val targetView = param.args.firstOrNull() as? View ?: return
                    if (!isMetroClosingTarget(targetView)) return
                    runCatching {
                        XposedHelpers.setFloatField(param.thisObject, "viewRadius", 0f)
                    }
                }
            })
        }

        // 2. 隐藏原生圆角图标叠加层，让应用窗口本身直接顺滑缩入方形动态磁贴，并在落定瞬间触发微弹反馈
        runCatching {
            XposedBridge.hookAllMethods(playerCls, "setupViews", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val targetView = param.args.getOrNull(1) as? View ?: return
                    if (!isMetroClosingTarget(targetView)) return

                    runCatching {
                        val containerView = XposedHelpers.callMethod(param.thisObject, "getContainerView")
                        if (containerView != null) {
                            (XposedHelpers.callMethod(containerView, "getBackgroundView") as? View)?.apply {
                                alpha = 0f
                                visibility = View.GONE
                            }
                            (XposedHelpers.callMethod(containerView, "getForegroundView") as? View)?.apply {
                                alpha = 0f
                                visibility = View.GONE
                            }
                        }
                    }

                    activeOverlayProvider()?.playTileLandingBounce(targetView)
                }
            })
            XposedBridge.log("[OneUIMetro] Hooked PlayerImpl for sharp Metro tile landing.")
        }.onFailure { err ->
            XposedBridge.log("[OneUIMetro] Hook PlayerImpl failed: ${err.message}")
        }
    }

    private fun extractClosingPackage(
        finderInstance: Any,
        args: Array<Any?>,
        originalData: Any?
    ): String? {
        // 优先从 TransitionTargets.getApps() 查找正在关闭（mode == 1）的 RemoteAnimationTarget
        val targets = args.getOrNull(1)
        if (targets != null) {
            val apps = runCatching {
                XposedHelpers.callMethod(targets, "getApps") as? Array<*>
            }.getOrNull()
            if (apps != null) {
                val closingTarget = apps.firstOrNull { target ->
                    target != null && runCatching { XposedHelpers.getIntField(target, "mode") == 1 }.getOrDefault(false)
                } ?: apps.firstOrNull { it != null }

                if (closingTarget != null) {
                    // 优先走三星原生 getTargetPackageName(RemoteAnimationTarget)
                    val nativePkg = runCatching {
                        XposedHelpers.callMethod(finderInstance, "getTargetPackageName", closingTarget) as? String
                    }.getOrNull()
                    if (!nativePkg.isNullOrBlank()) return nativePkg

                    // 兜底读 taskInfo.topActivity / baseActivity / realActivity
                    val taskInfo = runCatching { XposedHelpers.getObjectField(closingTarget, "taskInfo") }.getOrNull()
                    if (taskInfo != null) {
                        for (fieldName in arrayOf("topActivity", "baseActivity", "realActivity")) {
                            val comp = runCatching { XposedHelpers.getObjectField(taskInfo, fieldName) }.getOrNull()
                            val pkg = runCatching { XposedHelpers.callMethod(comp, "getPackageName") as? String }.getOrNull()
                            if (!pkg.isNullOrBlank()) return pkg
                        }
                    }
                }
            }
        }

        // 兜底从原始 FindClosingTargetData.intent 中提取包名
        if (originalData != null) {
            val intent = runCatching { XposedHelpers.getObjectField(originalData, "intent") as? Intent }.getOrNull()
            val pkg = intent?.component?.packageName ?: intent?.`package`
            if (!pkg.isNullOrBlank()) return pkg
        }

        return null
    }
}
