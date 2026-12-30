package ua.wristhub

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import kotlinx.serialization.json.Json
import ua.wristhub.core.Backup
import ua.wristhub.core.koshel.Bank
import ua.wristhub.core.koshel.KMerge
import ua.wristhub.core.koshel.KoshelCodec
import ua.wristhub.core.koshel.PrivatParse
import ua.wristhub.core.koshel.Xlsx

/** «Кошелі» settings: Monobank token and accounts, PrivatBank import, «my accounts», sources, calendar, dollars, shortcut, export. */
class KoshelSettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KoshelStore
    private lateinit var body: LinearLayout
    private var backup: BackupFlow? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "koshel")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KoshelStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.settingsHeader(this, "Кошелі"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        show()
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun section(title: String) = ui.settingsCard(title).also { body.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) }) }
    private fun switchRow(into: LinearLayout, text: String, on: Boolean, change: (Boolean) -> Unit) = into.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(6), 0, ui.dp(2))
        addView(ui.label(text, 15f), LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.switch(on, change))
    })

    private fun show() {
        body.removeAllViews()
        val k = store.load()
        val secret = KoshelSecret.of(this)
        section("Монобанк").apply {
            val has = secret?.monoToken?.isNotBlank() == true
            addView(ui.label(if (has) "Токен збережено (зашифровано, лише на цьому телефоні)." else "Токен — на api.monobank.ua: увійди QR-кодом із застосунку Монобанку й скопіюй особистий токен. Лише читання.", 12.5f, ui.muted))
            addView(ui.pill(if (has) "Замінити токен…" else "Ввести токен…", !has, 14f) { token() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            if (has) {
                k.accounts.filter { it.bank == Bank.MONO }.forEach { a ->
                    switchRow(this, a.name + (a.mask?.let { " · ${it.takeLast(4)}" } ?: ""), a.sync) { on -> store.update { x -> x.copy(accounts = x.accounts.map { if (it.id == a.id) it.copy(sync = on) else it }) } }
                }
                addView(ui.pill("Синхронізувати зараз", false, 14f) { KoshelSync.runNow(this@KoshelSettingsActivity); android.widget.Toast.makeText(this@KoshelSettingsActivity, "Синхронізація у фоні — банк дозволяє запит на хвилину", android.widget.Toast.LENGTH_LONG).show(); show() },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
                KoshelSync.status(this@KoshelSettingsActivity).takeIf { it.isNotEmpty() }?.let { addView(ui.label(it, 12.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) }) }
                addView(ui.pill("Видалити токен", false, 13f) {
                    AlertDialog.Builder(this@KoshelSettingsActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert).setMessage("Видалити токен? Завантажені операції лишаться.")
                        .setPositiveButton("Видалити") { _, _ -> secret?.monoToken = ""; KoshelSync.forget(this@KoshelSettingsActivity); show() }.setNegativeButton("Скасувати", null).showStyled()
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            }
        }
        section("ПриватБанк").apply {
            addView(ui.label("Приват24: картка → виписка → період → Excel. Повторний імпорт того самого періоду не дублює.", 12.5f, ui.muted))
            val n = k.ops.count { it.source == Bank.PRIVAT }
            if (n > 0) addView(ui.label("Імпортовано операцій: $n", 13f).apply { setPadding(0, ui.dp(4), 0, 0) })
            addView(ui.pill("Імпортувати виписку…", n == 0, 14f) {
                startActivityForResult(Intent.createChooser(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), "Виписка Привату (Excel)"), REQ_PRIVAT)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
        }
        if (ua.wristhub.core.koshel.KIncome.ensureBuiltins(k) !== k) { store.update { ua.wristhub.core.koshel.KIncome.ensureBuiltins(it) }; show(); return }
        section("Доходи").apply {
            addView(ui.label("Джерела — головне: їх заводиш сам, а банки й файли лише розкладають надходження по них за правилами (слова в описі, IBAN). «За нарахуваннями» (роботодавець, замовник) — дохід це нарахування, а надходження лише реалізують його; «за надходженнями» (держава, оренда) — дохід самі надходження. Готівковий і натуральний — завжди.", 12.5f, ui.muted))
            k.sources.forEach { src ->
                val n = k.statements.count { it.sourceId == src.id }
                val how = when (src.kind) { ua.wristhub.core.koshel.SourceKind.CASH -> "готівка → кишеня"; ua.wristhub.core.koshel.SourceKind.KIND -> "речі, з оцінкою"
                    else -> if (ua.wristhub.core.koshel.KIncome.mode(k, src) == ua.wristhub.core.koshel.SourceMode.ACCRUALS) "за нарахуваннями · $n" else "за надходженнями" }
                addView(ui.pill("${src.name} · ${src.currency} · $how" + (if (src.hidden) " · сховане" else ""), false, 13.5f) { editSource(src.id) },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            }
            addView(LinearLayout(this@KoshelSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, 0)
                addView(ui.pill("+ джерело", true, 13.5f) { newSource() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(6) })
                addView(ui.pill("+ нарахування", false, 13.5f) { KoshForms.accrual(this@KoshelSettingsActivity, ui, store, null) { show() } }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            addView(ui.pill("Імпорт нарахувань у джерело…", false, 13.5f) {
                val own = k.sources.filter { it.kind == ua.wristhub.core.koshel.SourceKind.OWN && ua.wristhub.core.koshel.KIncome.mode(k, it) == ua.wristhub.core.koshel.SourceMode.ACCRUALS }
                if (own.isEmpty()) { android.widget.Toast.makeText(this@KoshelSettingsActivity, "Немає джерела «за нарахуваннями» — «+ джерело»", android.widget.Toast.LENGTH_LONG).show(); return@pill }
                AlertDialog.Builder(this@KoshelSettingsActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("У яке джерело").setItems(own.map { it.name }.toTypedArray()) { _, i ->
                    importTarget = own[i].id
                    startActivityForResult(Intent.createChooser(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), "Нарахування (JSON)"), REQ_INCOME)
                }.showStyled()
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
        }
        section("Історія").apply {
            addView(ui.label("З якого року вести облік: раніше — лишається у файлі, але ніде не рахується (ціна життя, доходи, реалізація нарахувань).", 12.5f, ui.muted))
            val first = k.ops.minOfOrNull { it.date.take(4).toInt() } ?: KoshelStore.today().year
            val years = (first..KoshelStore.today().year).toList()
            addView(ui.pill("Вести облік з: " + (k.settings.since?.take(4) ?: "уся історія") + " ▾", false, 13.5f) {
                val items = listOf("уся історія") + years.map { "$it" }
                AlertDialog.Builder(this@KoshelSettingsActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Вести облік з").setItems(items.toTypedArray()) { _, i ->
                    store.update { it.copy(settings = it.settings.copy(since = if (i == 0) null else "${years[i - 1]}-01-01")) }; show()
                }.showStyled()
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
        }
        section("Мої рахунки").apply {
            addView(ui.label("Перекази на ці імена й IBAN — між своїми, не витрата. Ім'я з Монобанку додається само.", 12.5f, ui.muted))
            addView(ui.pill("Імена: " + (k.settings.myNames.joinToString(", ").ifEmpty { "—" }), false, 13f) { list("Імена (через кому)", k.settings.myNames) { v -> store.update { x -> x.copy(settings = x.settings.copy(myNames = v)) }; show() } },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
            addView(ui.pill("IBAN: " + (k.settings.myIbans.size.takeIf { it > 0 }?.let { "$it" } ?: "—"), false, 13f) { list("IBAN (через кому)", k.settings.myIbans) { v -> store.update { x -> x.copy(settings = x.settings.copy(myIbans = v)) }; show() } },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
        }
        section("Застосунки-джерела").apply {
            addView(ui.label("Їхні витрати уточнюють пари у виписці; без пари — рахуються окремо.", 12.5f, ui.muted))
            listOf("kolesa" to "Колеса", "builds" to "Будови", "oseli" to "Оселі").forEach { (key, name) ->
                val app = if (key == "builds") "remonty" else key
                switchRow(this, name + if (!Lab.on(this@KoshelSettingsActivity, app)) " (вимкнено в хабі)" else "", k.settings.sources[key] == true) { on ->
                    store.update { x -> x.copy(settings = x.settings.copy(sources = x.settings.sources + (key to on))) }
                }
            }
        }
        section("Календар «Кошелі»").apply {
            val cal = KoshelCalendar(this@KoshelSettingsActivity)
            addView(ui.label("Несплачені заплановані платежі — о 09:00, з нагадуванням заздалегідь.", 12.5f, ui.muted))
            switchRow(this, "Вести календар", k.settings.calendar && cal.hasPermission()) { on ->
                store.update { it.copy(settings = it.settings.copy(calendar = on)) }
                if (on && !cal.hasPermission()) requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), REQ_CAL)
            }
            addView(LinearLayout(this@KoshelSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(6), 0, 0); isBaselineAligned = false
                listOf(1, 3, 7).forEach { d -> addView(ui.pill("$d дн.", k.settings.remindDays == d, 13f) { store.update { it.copy(settings = it.settings.copy(remindDays = d)) }; show() }.fit(13f), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(4) }) }
            })
        }
        body.addView(ui.dualUsdCard(this, KoshelUsd.on(k), { v -> store.update { it.copy(usd = v) } }) { show() })
        Shortcuts.card(this, ui, body, "koshel")
        section("Експорт та імпорт").apply {
            val f = BackupFlow(this@KoshelSettingsActivity, "koshel", "koshel", KoshelCodec.VERSION,
                current = { Backup.wrap("koshel", KoshelCodec.VERSION, Json.parseToJsonElement(KoshelCodec.encode(store.load()))) },
                describe = { ok -> KoshelCodec.decode(ok.body.toString())?.let { "${it.ops.size} операцій, ${it.plans.size} планів" } },
                replace = { ok -> KoshelCodec.decode(ok.body.toString())?.let { store.save(it) }; show() },
                restore = { text -> (Backup.unwrap(text, "koshel", KoshelCodec.VERSION) as? Backup.Result.Ok)?.let { ok -> KoshelCodec.decode(ok.body.toString())?.let { store.save(it) } }; show() },
            ).also { backup = it }
            addView(ui.label("Усі дані «Кошелів» одним файлом (без токена Монобанку). Щоденна копія всього хаба — ⚙ хаба → «Резервні копії».", 12.5f, ui.muted))
            addView(LinearLayout(this@KoshelSettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(8), 0, 0)
                addView(ui.pill("Експорт…", false, 13f) { f.export() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ui.dp(8) })
                addView(ui.pill("Імпорт…", false, 13f) { f.import() }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
    }

    private fun token() {
        val f = EditText(this).apply { hint = "токен"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setTextColor(ui.text); importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS }
        val d = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Токен Монобанку")
            .setView(LinearLayout(this).apply { setPadding(ui.dp(20), 0, ui.dp(20), 0); addView(f, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null).showStyled().keyboard(f)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val t = f.text.toString().trim()
            if (t.length < 20) { f.error = "схоже не на токен"; return@setOnClickListener }
            val s = KoshelSecret.of(this) ?: run { android.widget.Toast.makeText(this, "Сховище ключів телефона недоступне", android.widget.Toast.LENGTH_LONG).show(); return@setOnClickListener }
            s.monoToken = t; KoshelSync.forget(this); KoshelSync.runNow(this)
            d.dismiss(); show()
        }
    }

    private fun list(title: String, cur: List<String>, done: (List<String>) -> Unit) {
        val f = EditText(this).apply { setText(cur.joinToString(", ")); setTextColor(ui.text) }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title)
            .setView(LinearLayout(this).apply { setPadding(ui.dp(20), 0, ui.dp(20), 0); addView(f, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Зберегти") { _, _ -> done(f.text.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()) }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    private fun importIncome(uris: List<android.net.Uri>) {
        Thread {
            val lines = uris.map { uri ->
                val file = runCatching { contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull()
                    ?: uri.lastPathSegment?.substringAfterLast('/') ?: "файл"
                try {
                    val text = contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                    val f = ua.wristhub.core.koshel.KIncome.parse(text).getOrElse { return@map "$file: ${it.message}" }
                    var sum: ua.wristhub.core.koshel.ImportSummary? = null
                    val target = importTarget ?: return@map "$file: не вибрано джерело"
                    store.update { k -> ua.wristhub.core.koshel.KIncome.mergeInto(k, f, target).also { sum = it.second }.first }
                    val r = sum!!
                    "$file → ${store.load().sources.firstOrNull { it.id == target }?.name ?: ""}: нових ${r.added}, замінено ${r.replaced}" +
                        r.warnings.joinToString("") { "\n   · $it" }
                } catch (e: Throwable) { "$file: не вдалося прочитати (${e.message ?: e.javaClass.simpleName})" }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Імпорт виписок").setMessage(lines.joinToString("\n"))
                    .setPositiveButton("Гаразд", null).showStyled()
                show()
            }
        }.start()
    }

    private fun editSource(id: String) {
        val src = store.load().sources.firstOrNull { it.id == id } ?: return
        fun upd(change: (ua.wristhub.core.koshel.IncomeSource) -> ua.wristhub.core.koshel.IncomeSource) {
            store.update { k -> k.copy(sources = k.sources.map { if (it.id == id) change(it) else it }) }; show()
        }
        val k0 = store.load()
        val builtIn = src.kind != ua.wristhub.core.koshel.SourceKind.OWN
        val mode = ua.wristhub.core.koshel.KIncome.mode(k0, src)
        val items = arrayOf("Назва: ${src.name}", "Валюта: ${src.currency}", "Правила — слова: ${src.payers.joinToString(", ").ifEmpty { "—" }}",
            if (src.hidden) "Показувати в списках" else "Сховати зі списків", if (builtIn) "Вбудоване — не видаляється" else "Видалити джерело з нарахуваннями",
            "Облік: " + if (mode == ua.wristhub.core.koshel.SourceMode.ACCRUALS) "за нарахуваннями → змінити" else "за надходженнями → змінити",
            "Правила — IBAN: ${src.ibans.joinToString(", ").ifEmpty { "—" }}",
            "Податки з нарахувань: " + if (ua.wristhub.core.koshel.LineKind.TAX in src.selfPaid) "сплачую сам із ФОП → змінити" else "утримує джерело → змінити")
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(src.name).setItems(items) { _, w ->
            when (w) {
                0 -> { val f = EditText(this).apply { setText(src.name); setTextColor(ui.text) }
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Назва джерела")
                        .setView(LinearLayout(this).apply { setPadding(ui.dp(20), 0, ui.dp(20), 0); addView(f, LinearLayout.LayoutParams(-1, -2)) })
                        .setPositiveButton("Зберегти") { _, _ -> f.text.toString().trim().takeIf { it.isNotEmpty() }?.let { n -> upd { it.copy(name = n) } } }
                        .setNegativeButton("Скасувати", null).showStyled() }
                1 -> { val cs = arrayOf("UAH", "USD")
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Валюта нарахування")
                        .setItems(cs) { _, i -> upd { it.copy(currency = cs[i]) } }.showStyled() }
                2 -> list("Платники (через кому): слова з опису надходження", src.payers) { v -> upd { it.copy(payers = v) } }
                3 -> upd { it.copy(hidden = !it.hidden) }
                5 -> if (!builtIn) {
                    if (mode == ua.wristhub.core.koshel.SourceMode.ACCRUALS && k0.statements.any { it.sourceId == id })
                        android.widget.Toast.makeText(this, "Нарахування цього джерела більше не рахуватимуться доходом — дохід дадуть надходження", android.widget.Toast.LENGTH_LONG).show()
                    upd { it.copy(mode = if (mode == ua.wristhub.core.koshel.SourceMode.ACCRUALS) ua.wristhub.core.koshel.SourceMode.RECEIPTS else ua.wristhub.core.koshel.SourceMode.ACCRUALS) } }
                6 -> list("IBAN рахунків, з яких приходить (через кому)", src.ibans) { v -> upd { it.copy(ibans = v) } }
                // A FOP pays its taxes itself: the statement's tax lines are then neither withheld nor spending (the payments are).
                7 -> if (!builtIn) upd { it.copy(selfPaid = if (ua.wristhub.core.koshel.LineKind.TAX in it.selfPaid) it.selfPaid - ua.wristhub.core.koshel.LineKind.TAX else it.selfPaid + ua.wristhub.core.koshel.LineKind.TAX) }
                4 -> if (!builtIn) AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setMessage("Видалити «${src.name}» і всі його нарахування? Операції банку лишаться.")
                    .setPositiveButton("Видалити") { _, _ -> store.update { k -> k.copy(sources = k.sources.filter { it.id != id }, statements = k.statements.filter { it.sourceId != id }) }; show() }
                    .setNegativeButton("Скасувати", null).showStyled()
            }
        }.showStyled()
    }

    private fun importPrivat(uri: android.net.Uri) {
        Thread {
            val msg = try {
                val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                // A binary .xls is a business (FOP) account statement; .xlsx — a card statement.
                val xls = bytes.size > 8 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte()
                val r = if (xls) ua.wristhub.core.koshel.PrivatBizParse.ops(ua.wristhub.core.koshel.Xls.rows(bytes)) else PrivatParse.ops(Xlsx.rows(bytes))
                if (r.ops.isEmpty()) "Не знайшов операцій у файлі — це виписка з Приват24 (картки — .xlsx, рахунок ФОП — .xls)?"
                else {
                    val before = store.load().ops.size
                    // A FOP account takes the closing balance of the newest statement.
                    store.update { k -> KMerge.ops(k.copy(accounts = k.accounts.map { a -> r.accounts.firstOrNull { it.id == a.id && it.balanceDate != null && (a.balanceDate == null || it.balanceDate!! > a.balanceDate!!) }
                        ?.let { n -> a.copy(balance = n.balance, balanceDate = n.balanceDate) } ?: a } + r.accounts.filter { a -> k.accounts.none { it.id == a.id } }), r.ops) }
                    val added = store.load().ops.size - before
                    "Імпортовано: нових $added з ${r.ops.size}" + if (r.errors > 0) " · не прочитано рядків: ${r.errors}" else ""
                }
            } catch (e: Throwable) { "Не вдалося прочитати файл: ${e.message ?: e.javaClass.simpleName}" }
            runOnUiThread { if (!isDestroyed) { android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show(); show() } }
        }.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAL) Thread { KoshelCalendar(this).sync(); runOnUiThread { if (!isDestroyed) show() } }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PRIVAT) { if (resultCode == RESULT_OK) data?.data?.let { importPrivat(it) }; return }
        if (requestCode == REQ_INCOME) {
            if (resultCode != RESULT_OK || data == null) return
            val uris = data.clipData?.let { c -> (0 until c.itemCount).map { c.getItemAt(it).uri } } ?: listOfNotNull(data.data)
            importIncome(uris); return
        }
        backup?.onResult(requestCode, resultCode, data)?.let { if (it) show() }
    }

    /** The source «Імпорт нарахувань» puts a file's statements into (chosen before the file). */
    private var importTarget: String? = null

    private fun newSource() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val name = EditText(this).apply { hint = "Назва (RG, Держава, Оренда…)"; setTextColor(ui.text) }.also { box.addView(it) }
        val words = EditText(this).apply { hint = "Слова надходжень, через кому (необов'язково)"; setTextColor(ui.text) }.also { box.addView(it) }
        var usd = false; var accruals = false
        val curB = BuildsForms.wide(ui, box); val modeB = BuildsForms.wide(ui, box)
        fun paint() { curB.text = "Валюта: " + if (usd) "USD" else "UAH"; modeB.text = "Облік: " + if (accruals) "за нарахуваннями (роботодавець, замовник)" else "за надходженнями (держава, оренда)" }
        curB.setOnClickListener { usd = !usd; paint() }; modeB.setOnClickListener { accruals = !accruals; paint() }; paint()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Нове джерело доходу").setView(box)
            .setPositiveButton("Додати") { _, _ ->
                val n = name.text.toString().trim(); if (n.isEmpty()) return@setPositiveButton
                val src = ua.wristhub.core.koshel.IncomeSource(java.util.UUID.randomUUID().toString().take(8), n, if (usd) "USD" else "UAH",
                    words.text.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() },
                    mode = if (accruals) ua.wristhub.core.koshel.SourceMode.ACCRUALS else ua.wristhub.core.koshel.SourceMode.RECEIPTS)
                store.update { it.copy(sources = it.sources + src) }; show()
            }.setNegativeButton("Скасувати", null).showStyled()
    }

    companion object { private const val REQ_CAL = 73; private const val REQ_PRIVAT = 74; private const val REQ_INCOME = 75 }
}
