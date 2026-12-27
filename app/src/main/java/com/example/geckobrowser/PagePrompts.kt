package com.example.geckobrowser

import android.app.Activity
import android.app.AlertDialog
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/**
 * Dialogy, které si stránka vyžádá. GeckoView je samo nekreslí: bez této třídy by nefungovaly
 * rozbalovací seznamy <select> ani alert(), confirm() a prompt().
 */
class PagePrompts(private val activity: Activity) : PromptDelegate {

    override fun onAlertPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.AlertPrompt,
    ): GeckoResult<PromptResponse>? = show(prompt, prompt.message) { _ ->
        setPositiveButton(android.R.string.ok, null)
    }

    override fun onButtonPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.ButtonPrompt,
    ): GeckoResult<PromptResponse>? = show(prompt, prompt.message) { result ->
        setPositiveButton(android.R.string.ok) { _, _ ->
            result.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE))
        }
        setNegativeButton(android.R.string.cancel) { _, _ ->
            result.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE))
        }
    }

    override fun onTextPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.TextPrompt,
    ): GeckoResult<PromptResponse>? = show(prompt, prompt.message) { result ->
        val input = EditText(activity).apply { setText(prompt.defaultValue) }
        setView(input)
        setPositiveButton(android.R.string.ok) { _, _ ->
            result.complete(prompt.confirm(input.text.toString()))
        }
        setNegativeButton(android.R.string.cancel, null)
    }

    override fun onBeforeUnloadPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.BeforeUnloadPrompt,
    ): GeckoResult<PromptResponse>? =
        askYesNo(prompt, R.string.leave_page) { prompt.confirm(it) }

    override fun onRepostConfirmPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.RepostConfirmPrompt,
    ): GeckoResult<PromptResponse>? =
        askYesNo(prompt, R.string.resend_form) { prompt.confirm(it) }

    override fun onChoicePrompt(
        session: GeckoSession,
        prompt: ChoicePrompt,
    ): GeckoResult<PromptResponse>? {
        val rows = flatten(prompt.choices)
        val multiple = prompt.type == ChoicePrompt.Type.MULTIPLE
        val list = ListView(activity)
        list.adapter = ChoiceAdapter(activity, prompt.type, rows)
        list.choiceMode = when (prompt.type) {
            ChoicePrompt.Type.MULTIPLE -> ListView.CHOICE_MODE_MULTIPLE
            ChoicePrompt.Type.SINGLE -> ListView.CHOICE_MODE_SINGLE
            else -> ListView.CHOICE_MODE_NONE
        }
        rows.forEachIndexed { i, row -> if (row.choice.selected) list.setItemChecked(i, true) }

        lateinit var dialog: AlertDialog
        return show(prompt, prompt.message, onCreated = { dialog = it }) { result ->
            setView(list)
            if (multiple) {
                setPositiveButton(android.R.string.ok) { _, _ ->
                    val ids = rows.filterIndexed { i, _ -> list.isItemChecked(i) }.map { it.choice.id }
                    result.complete(prompt.confirm(ids.toTypedArray()))
                }
                setNegativeButton(android.R.string.cancel, null)
            } else {
                list.setOnItemClickListener { _, _, position, _ ->
                    if (!prompt.isComplete) result.complete(prompt.confirm(rows[position].choice.id))
                    dialog.dismiss()
                }
            }
        }
    }

    private fun askYesNo(
        prompt: BasePrompt,
        message: Int,
        confirm: (AllowOrDeny) -> PromptResponse,
    ): GeckoResult<PromptResponse>? = show(prompt, activity.getString(message)) { result ->
        setPositiveButton(android.R.string.ok) { _, _ -> result.complete(confirm(AllowOrDeny.ALLOW)) }
        setNegativeButton(android.R.string.cancel) { _, _ -> result.complete(confirm(AllowOrDeny.DENY)) }
    }

    /** Zobrazí dialog. Zavření bez volby (tlačítko Zpět, klepnutí mimo) stránce ohlásí zrušení. */
    private fun show(
        prompt: BasePrompt,
        message: String?,
        onCreated: (AlertDialog) -> Unit = {},
        build: AlertDialog.Builder.(GeckoResult<PromptResponse>) -> Unit,
    ): GeckoResult<PromptResponse>? {
        if (activity.isFinishing || activity.isDestroyed) return null
        val result = GeckoResult<PromptResponse>()
        val builder = AlertDialog.Builder(activity)
        if (!prompt.title.isNullOrEmpty()) builder.setTitle(prompt.title)
        if (!message.isNullOrEmpty()) builder.setMessage(message)
        builder.build(result)
        val dialog = builder.create()
        dialog.setOnDismissListener { if (!prompt.isComplete) result.complete(prompt.dismiss()) }
        onCreated(dialog)
        // Stránka může dialog sama zrušit, například když mezitím přejde jinam.
        prompt.delegate = object : PromptDelegate.PromptInstanceDelegate {
            override fun onPromptDismiss(prompt: BasePrompt) = dialog.dismiss()
        }
        dialog.show()
        return result
    }

    private class Row(val choice: ChoicePrompt.Choice, val isHeader: Boolean, val enabled: Boolean, val indent: Int)

    /** Převede i vnořené skupiny <optgroup> na jeden seznam řádků. */
    private fun flatten(
        choices: Array<ChoicePrompt.Choice>,
        indent: Int = 0,
        parentEnabled: Boolean = true,
    ): List<Row> = choices.flatMap { choice ->
        val items = choice.items
        val enabled = parentEnabled && !choice.disabled
        when {
            choice.separator -> emptyList()
            items != null -> listOf(Row(choice, true, false, indent)) + flatten(items, indent + 1, enabled)
            else -> listOf(Row(choice, false, enabled, indent))
        }
    }

    private class ChoiceAdapter(activity: Activity, type: Int, private val rows: List<Row>) :
        ArrayAdapter<String>(
            activity,
            when (type) {
                ChoicePrompt.Type.MULTIPLE -> android.R.layout.simple_list_item_multiple_choice
                ChoicePrompt.Type.SINGLE -> android.R.layout.simple_list_item_single_choice
                else -> android.R.layout.simple_list_item_1
            },
            rows.map { "    ".repeat(it.indent) + it.choice.label },
        ) {
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = rows[position].enabled

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            super.getView(position, convertView, parent).apply {
                alpha = if (rows[position].enabled || rows[position].isHeader) 1f else 0.4f
            }
    }
}
