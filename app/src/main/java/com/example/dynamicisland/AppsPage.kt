package com.example.dynamicisland

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ResolveInfo
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView

/**
 * A list of launcher apps with a switch each, stored as a string set under [key].
 * allowMode = true : switch ON means the app is allowed (the set holds blocked apps).
 * allowMode = false: switch ON means the rule applies to the app (the set holds those apps).
 */
class AppsPage(
    private val act: Activity,
    private val ui: Ui,
    private val prefs: SharedPreferences,
    private val key: String,
    private val allowMode: Boolean,
    private val description: String,
    private val onLabel: String,
    private val offLabel: String
) {
    private class Row(val label: String, val pkg: String, val info: ResolveInfo)
    private class Holder(val icon: ImageView, val name: TextView, val sw: Switch)

    private val pm = act.packageManager
    private val all = ArrayList<Row>()
    private val shown = ArrayList<Row>()
    private val set: MutableSet<String> = HashSet(prefs.getStringSet(key, emptySet()) ?: emptySet())
    private var query = ""

    private fun isOn(pkg: String): Boolean = if (allowMode) pkg !in set else pkg in set

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = shown.size
        override fun getItem(position: Int): Any = shown[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val holder: Holder
            val v: View
            if (convertView == null) {
                val row = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ui.dp(16), ui.dp(9), ui.dp(16), ui.dp(9))
                }
                val icon = ImageView(act)
                val name = ui.text("", 16f, ui.pal.text).apply { maxLines = 1 }
                val sw = Switch(act)
                row.addView(icon, ui.lp(ui.dp(40), ui.dp(40)).apply { rightMargin = ui.dp(14) })
                row.addView(name, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(sw)
                holder = Holder(icon, name, sw)
                row.tag = holder
                v = row
            } else {
                v = convertView
                holder = convertView.tag as Holder
            }
            val item = shown[position]
            holder.name.text = item.label
            holder.icon.setImageDrawable(item.info.loadIcon(pm))
            holder.sw.setOnCheckedChangeListener(null)
            holder.sw.isChecked = isOn(item.pkg)
            holder.sw.setOnCheckedChangeListener { _, on ->
                if (on == allowMode) set.remove(item.pkg) else set.add(item.pkg)
                save()
            }
            return v
        }
    }

    private fun save() {
        prefs.edit().putStringSet(key, HashSet(set)).apply()
    }

    private fun filter() {
        shown.clear()
        val q = query.trim().lowercase()
        for (r in all) if (q.isEmpty() || r.label.lowercase().contains(q)) shown.add(r)
        adapter.notifyDataSetChanged()
    }

    fun build(): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(ui.text(description, 12.5f, ui.pal.sub).apply {
            setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(8))
        })

        val search = EditText(act).apply {
            hint = "Search apps"
            setSingleLine()
            textSize = 15f
            setTextColor(ui.pal.text)
            setHintTextColor(ui.pal.sub)
            background = ui.rounded(ui.pal.chip, 12f)
            setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString().orEmpty()
                    filter()
                }
            })
        }
        root.addView(search, ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = ui.dp(16)
            rightMargin = ui.dp(16)
        })

        val buttons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(ui.button(offLabel, false) {
            set.clear()
            save()
            adapter.notifyDataSetChanged()
        }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = ui.dp(8) })
        buttons.addView(ui.button(onLabel, false) {
            set.addAll(all.map { it.pkg })
            save()
            adapter.notifyDataSetChanged()
        }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(buttons, ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = ui.dp(16)
            rightMargin = ui.dp(16)
            topMargin = ui.dp(8)
            bottomMargin = ui.dp(6)
        })

        val list = ListView(act).apply {
            divider = null
            adapter = this@AppsPage.adapter
            clipToPadding = false
            setPadding(0, 0, 0, ui.dp(8))
        }
        root.addView(list, ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        Thread {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val rows = pm.queryIntentActivities(intent, 0)
                .map { Row(it.loadLabel(pm).toString(), it.activityInfo.packageName, it) }
                .distinctBy { it.pkg }
                .filter { it.pkg != act.packageName }
                .sortedBy { it.label.lowercase() }
            act.runOnUiThread {
                all.clear()
                all.addAll(rows)
                filter()
            }
        }.start()
        return root
    }
}
