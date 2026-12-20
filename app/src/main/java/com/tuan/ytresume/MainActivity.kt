package com.tuan.ytresume

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.*

class MainActivity : Activity() {
    private lateinit var listView: ListView
    private lateinit var resumeBtn: Button
    private var items: List<Store.Item> = emptyList()

    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()

    private fun fmt(sec: Double): String {
        val s = sec.toInt()
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60)
        else "%d:%02d".format(s / 60, s % 60)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(16), dp(12), dp(12))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val input = EditText(this).apply {
            hint = "Dán link YouTube"
            setSingleLine()
        }
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val addBtn = Button(this).apply { text = "Thêm" }
        row.addView(addBtn)
        root.addView(row)

        resumeBtn = Button(this).apply { text = "▶ Xem tiếp video gần nhất" }
        root.addView(resumeBtn)

        listView = ListView(this)
        root.addView(listView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        addBtn.setOnClickListener {
            val id = Store.extractId(input.text.toString())
            if (id == null) {
                Toast.makeText(this, "Link không hợp lệ", Toast.LENGTH_SHORT).show()
            } else {
                Store.add(this, id)
                input.setText("")
                refresh()
            }
        }
        resumeBtn.setOnClickListener {
            Store.lastWatched(this)?.let { open(it.id) }
        }
        listView.setOnItemClickListener { _, _, pos, _ -> open(items[pos].id) }
        listView.setOnItemLongClickListener { _, _, pos, _ ->
            AlertDialog.Builder(this)
                .setMessage("Xóa video này khỏi danh sách?")
                .setPositiveButton("Xóa") { _, _ -> Store.remove(this, items[pos].id); refresh() }
                .setNegativeButton("Hủy", null)
                .show()
            true
        }
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
            Store.extractId(text)?.let { Store.add(this, it) }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun open(id: String) {
        startActivity(Intent(this, PlayerActivity::class.java).putExtra("id", id))
    }

    private fun refresh() {
        items = Store.load(this).sortedByDescending { it.last }
        resumeBtn.visibility = if (Store.lastWatched(this) != null) View.VISIBLE else View.GONE
        listView.adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(p: Int) = items[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, v: View?, parent: ViewGroup?): View {
                val view = v ?: layoutInflater.inflate(android.R.layout.simple_list_item_2, parent, false)
                val it = items[p]
                view.findViewById<TextView>(android.R.id.text1).text = it.title
                view.findViewById<TextView>(android.R.id.text2).text =
                    if (it.dur > 0) "${it.percent}% • ${fmt(it.pos)} / ${fmt(it.dur)}" else "Chưa xem"
                return view
            }
        }
    }
}
