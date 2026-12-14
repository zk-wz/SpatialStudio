package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.windowhost.DeskPropKind
import com.zkwz.spatialstudio.windowhost.DeskWidgetKind
import com.zkwz.spatialstudio.windowhost.R as HostR

internal class DeskShortcut<K>(val kind: K, val title: Int, val icon: Int, val preview: Int)

internal val widgetShortcuts = DeskWidgetKind.entries.map { kind ->
    when (kind) {
        DeskWidgetKind.NOTEBOOK -> DeskShortcut(kind, R.string.widgets_notebook, R.drawable.ic_widget_notepad, R.drawable.env_object_notebook)
        DeskWidgetKind.CALENDAR -> DeskShortcut(kind, HostR.string.desk_widget_calendar, R.drawable.ic_widget_calendar, R.drawable.env_object_calendar)
        DeskWidgetKind.CLOCK -> DeskShortcut(kind, HostR.string.desk_widget_clock, R.drawable.ic_widget_clock, R.drawable.env_object_clock)
        DeskWidgetKind.AUDIO_VISUALIZER -> DeskShortcut(kind, HostR.string.desk_widget_audio, R.drawable.ic_widget_audio, R.drawable.env_object_audio_visualizer)
    }
}

internal val propShortcuts = DeskPropKind.entries.map { kind ->
    when (kind) {
        DeskPropKind.TABLE -> DeskShortcut(kind, kind.titleRes, R.drawable.ic_prop_table, R.drawable.env_object_table)
        DeskPropKind.BLACKBOARD -> DeskShortcut(kind, kind.titleRes, R.drawable.ic_prop_blackboard, R.drawable.env_object_blackboard)
    }
}
