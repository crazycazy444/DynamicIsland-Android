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

/** Per-app notification filter: which apps are allowed to appear in the island. */
class AppsPage(
    private val act: Activity,
    private val ui: Ui,
    private val prefs: SharedPreferences
) {
    private class Row(val label: String, val pkg: String, val info: ResolveInfo)
    private class Holder(val icon: ImageView, val name: TextView, val sw: Switch)

    private val pm = act.packageManager
    private val all = ArrayList<Row>()
    private val shown = ArrayList<Row>()
    private val blocked: MutableSet<String> = HashSet(prefs.getStringSet("blocked", emptySet()) ?: emptySet())
    private var query = ""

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
                    setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
                }
                val icon = ImageView(act)
                val name = ui.text("", 15f, ui.pal.text)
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
            holder.sw.isChecked = item.pkg !in blocked
            holder.sw.setOnCheckedChangeListener { _, on ->
                if (on) blocked.remove(item.pkg) else blocked.add(item.pkg)
                save()
            }
            return v
        }
    }

    private fun save() {
        prefs.edit().putStringSet("blocked", HashSet(blocked)).apply()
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
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0)
        }
        root.addView(ui.text("Choose which apps may show notifications in the island. Calls and alarms always show.", 12f, ui.pal.sub))

        val search = EditText(act).apply {
            hint = "Search apps"
            setSingleLine()
            setTextColor(ui.pal.text)
            setHintTextColor(ui.pal.sub)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString().orEmpty()
                    filter()
                }
            })
        }
        root.addView(search)

        val buttons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(ui.button("Allow all", false) {
            blocked.clear()
            save()
            adapter.notifyDataSetChanged()
        }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = ui.dp(8) })
        buttons.addView(ui.button("Block all", false) {
            for (r in all) blocked.add(r.pkg)
            save()
            adapter.notifyDataSetChanged()
        }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(buttons, ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ui.dp(6)
            bottomMargin = ui.dp(6)
        })

        val list = ListView(act).apply {
            divider = null
            adapter = this@AppsPage.adapter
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
