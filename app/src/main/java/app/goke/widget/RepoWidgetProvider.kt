package app.goke.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import android.widget.RemoteViews
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import java.time.LocalDateTime

/** 仓库就绪型桌面小组件基类：统一委托 `onUpdate`、`onAppWidgetOptionsChanged`、`onDisabled` 与 `refreshAll`。 */
abstract class RepoWidgetProvider<Prepared> : AppWidgetProvider() {
    protected open val listViewId: Int? = null

    protected abstract fun prepare(
        appCtx: Context,
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime,
    ): Prepared

    protected abstract fun buildWidget(
        appCtx: Context,
        appWidgetId: Int,
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime,
        size: WidgetKit.SizeClass,
        prepared: Prepared,
    ): RemoteViews

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        WidgetKit.onUpdateAfterRepoReady(
            receiver = this,
            ctx = context,
            manager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            listViewId = listViewId,
            prepare = ::prepare,
            build = ::buildWidget,
        )
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        WidgetKit.onOptionsChangedAfterRepoReady(
            receiver = this,
            ctx = context,
            manager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            listViewId = listViewId,
            prepare = ::prepare,
            build = { appCtx, snap, st, now, size, prepared ->
                buildWidget(appCtx, appWidgetId, snap, st, now, size, prepared)
            },
        )
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        onAllProvidersDisabled(context)
        WidgetKit.onProviderDisabled(context, this::class.java)
    }

    /** 最后一个桌面小组件被移除时的子类扩展点（保持 onDisabled 生命周期由基类声明）。 */
    internal open fun onAllProvidersDisabled(context: Context) {}

    internal fun refreshAll(
        ctx: Context,
        snap: Snapshot,
        st: Settings,
        rescheduleTick: Boolean = true,
    ) {
        WidgetKit.refreshAllRepoWidgets(
            ctx = ctx,
            providerClass = this::class.java,
            snap = snap,
            st = st,
            rescheduleTick = rescheduleTick,
            listViewId = listViewId,
            prepare = { now -> prepare(ctx, snap, st, now) },
            build = { appWidgetId, now, size, prepared ->
                buildWidget(ctx, appWidgetId, snap, st, now, size, prepared)
            },
        )
    }
}
