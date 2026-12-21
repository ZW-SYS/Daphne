/*
 * Daphne – libxposed IXposedService for module apps (GPL-3.0).
 *
 * Modern Xposed modules (libxposed API 100+) open their own settings UI and ask "is the framework
 * active, what is my scope, give me my remote preferences" through an IXposedService binder that
 * the framework pushes into the module's process: the module ships
 * io.github.libxposed.service.XposedProvider at "<module>.XposedService", and the framework calls
 * it with method "SendBinder" and the binder in the extras. Without that push a module's UI says
 * "framework not activated" and cannot request scope.
 *
 * Ported from FPA's ModuleXposedServiceSupport (fun.fpa.scope, GPL-3.0, HiCore / QTool,
 * github.com/armv7a/FPA de92d57): same extras (every key FPA sends, plus Shizuku's BinderContainer),
 * same delivery through IActivityManager.getContentProviderExternal + IContentProvider.call,
 * same per-module service with caller check, same remote-preference diff format and API 102
 * properties. Differences: it runs in Daphne's own process (FPA runs a Shizuku UserService) and
 * talks to the system through Daphne's own privileged service (ShizukuBinderWrapper), so scope and
 * remote preferences are the very same data the scope page and the patched apps' FrameworkBridge
 * use – no second store under /data/local/tmp. Without the service it still pushes the binder
 * through a plain ContentResolver call (works when the module's provider is exported, which
 * libxposed's is) whenever Daphne starts or the 模块 tab opens.
 */
package moe.shizuku.manager.daphne.fpa

import android.app.ActivityManager
import android.app.IActivityManager
import android.content.Context
import android.content.IContentProvider
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import io.github.libxposed.service.IXposedScopeCallback
import io.github.libxposed.service.IXposedService
import moe.shizuku.api.BinderContainer
import moe.shizuku.manager.BuildConfig
import moe.shizuku.manager.daphne.Priv
import rikka.hidden.compat.adapter.ProcessObserverAdapter
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.util.concurrent.ConcurrentHashMap

/** One IXposedService per module package, bound to that module's uid. */
class DaphneXposedService(private val ctx: Context, private val module: String) : IXposedService.Stub() {

    private fun ensureModuleCaller() {
        val uid = Binder.getCallingUid()
        if (uid == android.os.Process.myUid()) return
        val pkgs = ctx.packageManager.getPackagesForUid(uid).orEmpty()
        if (module !in pkgs) throw RemoteException("uid $uid is not $module")
    }

    override fun getApiVersion(): Int = IXposedService.LIB_API
    override fun getFrameworkName(): String = "FPA (Daphne)"
    override fun getFrameworkVersion(): String = BuildConfig.VERSION_NAME
    override fun getFrameworkVersionCode(): Long = BuildConfig.VERSION_CODE.toLong()
    override fun getFrameworkProperties(): Long = IXposedService.PROP_CAP_REMOTE

    override fun getScope(): MutableList<String> {
        ensureModuleCaller()
        return Fpa.targetsOf(ctx, module).toMutableList()
    }

    /**
     * FPA approves a module's scope request straight away for apps that are patched (a patched app
     * is one the user already chose to inject); Daphne does the same and only for patched apps.
     */
    override fun requestScope(packages: MutableList<String>?, callback: IXposedScopeCallback?) {
        runCatching { ensureModuleCaller() }.onFailure { callback?.onScopeRequestFailed(it.message); return }
        try {
            val patched = Fpa.patchedApps(ctx).map { it.packageName }.toSet()
            val approved = packages.orEmpty().map { it.trim() }.filter { it.isNotEmpty() && it in patched }.distinct()
            val api = Fpa.module(ctx, module)?.defaultApi ?: 0
            approved.forEach { target ->
                val m = Fpa.scope(ctx, target).toMutableMap()
                m[module] = ScopeEntry(true, m[module]?.api ?: api)
                Fpa.saveScope(ctx, target, m)
                Fpa.syncScopeFile(ctx, target)
            }
            callback?.onScopeRequestApproved(approved)
        } catch (t: Throwable) {
            callback?.onScopeRequestFailed(t.toString())
        }
    }

    override fun removeScope(packages: MutableList<String>?) {
        ensureModuleCaller()
        packages.orEmpty().forEach { target ->
            val m = Fpa.scope(ctx, target).toMutableMap()
            val cur = m[module] ?: return@forEach
            m[module] = cur.copy(enabled = false)
            Fpa.saveScope(ctx, target, m)
            Fpa.syncScopeFile(ctx, target)
        }
    }

    private fun store() = RemoteAccess.get(ctx)

    override fun requestRemotePreferences(group: String?): Bundle { ensureModuleCaller(); return store().prefsBundle(module, group) }
    override fun updateRemotePreferences(group: String?, diff: Bundle?) { ensureModuleCaller(); store().applyDiff(module, group, diff) }
    override fun deleteRemotePreferences(group: String?) { ensureModuleCaller(); store().applyDiff(module, group, Bundle().apply { putBoolean("clear", true) }) }
    override fun listRemoteFiles(): Array<String> { ensureModuleCaller(); return store().moduleFiles(module) }
    override fun openRemoteFile(name: String?): ParcelFileDescriptor { ensureModuleCaller(); return store().openModuleFile(module, name) }
    override fun deleteRemoteFile(name: String?): Boolean { ensureModuleCaller(); return store().deleteModuleFile(module, name) }
}

/** Delivers [DaphneXposedService] binders to module processes, like FPA's daemon. */
object XposedServicePush {
    private const val TAG = "DaphneXposedPush"
    private val BINDER_KEYS = arrayOf(
        "moe.shizuku.privileged.api.intent.extra.BINDER", "binder", "BINDER", "service", "IXposedService",
        "io.github.libxposed.service.BINDER"
    )
    private val services = ConcurrentHashMap<String, DaphneXposedService>()
    @Volatile private var observer: ProcessObserverAdapter? = null
    private val lastPush = ConcurrentHashMap<Int, Long>()

    private fun binderFor(ctx: Context, module: String) =
        services.getOrPut(module) { DaphneXposedService(ctx.applicationContext ?: ctx, module) }

    private fun extras(ctx: Context, module: String): Bundle {
        val b = binderFor(ctx, module).asBinder()
        return Bundle().apply {
            putParcelable(BINDER_KEYS[0], BinderContainer(b))
            BINDER_KEYS.forEach { putBinder(it, b) }
            putString("packageName", module)
        }
    }

    /** Modern (libxposed) modules only: legacy modules have no XposedProvider. */
    private fun modernModules(ctx: Context) = Fpa.modules(ctx).filter { it.modern }

    private fun privilegedAm(): IActivityManager? = runCatching {
        if (!Shizuku.pingBinder()) return null
        IActivityManager.Stub.asInterface(ShizukuBinderWrapper(SystemServiceHelper.getSystemService(Context.ACTIVITY_SERVICE)))
    }.getOrNull()

    /** Pushes the binder to one module; true when its provider took the call. */
    fun push(ctx: Context, module: String): Boolean {
        val authority = module + IXposedService.AUTHORITY_SUFFIX
        // 1. As Daphne: works for an exported provider (libxposed's XposedProvider is exported).
        val plain = runCatching {
            ctx.contentResolver.call(Uri.parse("content://$authority"), IXposedService.SEND_BINDER, null, extras(ctx, module)); true
        }.getOrElse { Log.d(TAG, "plain push to $module: $it"); false }
        if (plain) return true
        // 2. As shell/root through Daphne's service, exactly like FPA's daemon.
        val am = privilegedAm() ?: return false
        val token = Binder()
        return try {
            val user = android.os.Process.myUid() / 100000
            // Getting another app's provider needs ACCESS_CONTENT_PROVIDERS_EXTERNALLY (shell has
            // it); the call itself is then made from Daphne's process with Daphne's own identity.
            val holder = (if (Build.VERSION.SDK_INT >= 29) am.getContentProviderExternal(authority, user, token, authority)
                else am.getContentProviderExternal(authority, user, token)) ?: return false
            val provider: IContentProvider = holder.provider ?: return false
            when {
                Build.VERSION.SDK_INT >= 31 ->
                    provider.call(ctx.attributionSource, authority, IXposedService.SEND_BINDER, null, extras(ctx, module))
                Build.VERSION.SDK_INT >= 30 -> provider.call(ctx.packageName, null, authority, IXposedService.SEND_BINDER, null, extras(ctx, module))
                Build.VERSION.SDK_INT >= 29 -> provider.call(ctx.packageName, authority, IXposedService.SEND_BINDER, null, extras(ctx, module))
                else -> provider.call(ctx.packageName, IXposedService.SEND_BINDER, null, extras(ctx, module))
            }
            true
        } catch (t: Throwable) {
            Log.w(TAG, "privileged push to $module failed", t); false
        } finally {
            runCatching { am.removeContentProviderExternal(authority, token) }
        }
    }

    /** Pushes to every installed modern module (Daphne start, 模块 tab, service start). */
    fun pushAll(ctx: Context) {
        runCatching { modernModules(ctx).forEach { push(ctx, it.packageName) } }
            .onFailure { Log.w(TAG, "pushAll", it) }
    }

    /**
     * With the service up: watch for module processes (foreground activity = the module's own UI
     * opened) and push again, as FPA's daemon does with its process/uid observers.
     */
    fun onServiceAvailable(ctx: Context) {
        val app = ctx.applicationContext ?: ctx
        pushAll(app)
        if (observer != null) return
        val am = privilegedAm() ?: return
        val obs = object : ProcessObserverAdapter() {
            override fun onForegroundActivitiesChanged(pid: Int, uid: Int, foregroundActivities: Boolean) {
                if (foregroundActivities) onUid(app, uid)
            }
            override fun onProcessStarted(pid: Int, processUid: Int, packageUid: Int, packageName: String?, processName: String?) {
                onUid(app, packageUid)
            }
        }
        runCatching { am.registerProcessObserver(obs); observer = obs }
            .onFailure { Log.w(TAG, "registerProcessObserver", it) }
    }

    private fun onUid(ctx: Context, uid: Int) {
        if (uid < 10000) return
        val now = System.currentTimeMillis()
        if (now - (lastPush[uid] ?: 0L) < 3000) return
        val pkgs = ctx.packageManager.getPackagesForUid(uid) ?: return
        val modules = pkgs.filter { p -> Fpa.module(ctx, p)?.modern == true }
        if (modules.isEmpty()) return
        lastPush[uid] = now
        Thread({ modules.forEach { push(ctx, it) } }, "daphne-xposed-push").start()
    }

    @Suppress("unused")
    private fun isRunning(ctx: Context, pkg: String): Boolean = runCatching {
        ctx.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty().any { pkg in it.pkgList.orEmpty() }
    }.getOrDefault(false)

    @Suppress("unused")
    private fun hasQueryAll(ctx: Context) =
        ctx.checkSelfPermission("android.permission.QUERY_ALL_PACKAGES") == PackageManager.PERMISSION_GRANTED
}
