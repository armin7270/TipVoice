package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.data.EditResult
import ir.tipstopnetwork.tipvoice.data.ListEditing
import ir.tipstopnetwork.tipvoice.data.Snippet
import ir.tipstopnetwork.tipvoice.ui.components.AddFab
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.CompactDialog
import ir.tipstopnetwork.tipvoice.ui.components.EmptyState
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.IconButton
import ir.tipstopnetwork.tipvoice.ui.components.SearchField
import ir.tipstopnetwork.tipvoice.ui.components.themedFieldColors
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/** Custom dictionary: names and jargon sent as the speech-to-text prompt and cleanup hint. */
@Composable
fun DictionaryScreen(
    terms: List<String>,
    onTermsChange: (List<String>) -> Unit,
    onBack: () -> Unit,
    initialQuery: String = "",
    initialShowAdd: Boolean = false,
) {
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var showAdd by rememberSaveable { mutableStateOf(initialShowAdd) }
    val shown = ListEditing.filterTerms(terms, query)

    Box(Modifier.fillMaxSize()) {
    GlassScreen(
        title = t("واژه‌نامه", "Dictionary"),
        onBack = onBack,
        floatingAction = { AddFab(onClick = { showAdd = true }, contentDescription = t("افزودن واژه", "Add word")) },
    ) {
        Text(
            t("نام‌ها و اصطلاحاتی که TipVoice باید درست بنویسد. این‌ها به‌عنوان راهنما برای سرور گفتار شما فرستاده می‌شوند.", "Names and jargon TipVoice should spell correctly. They are sent as a hint to your speech server."),
            style = MaterialTheme.typography.bodyMedium,
            color = Hd.colors.textSecondary,
        )
        if (terms.isNotEmpty()) SearchField(query, { query = it }, t("جستجوی واژه‌ها", "Search words"))
        when {
            terms.isEmpty() -> EmptyState(
                t("هنوز واژه‌ای نیست", "No words yet"),
                t("نام‌ها، محصولات یا اصطلاحات را اضافه کنید تا همان‌طور که می‌نویسید رونویسی شوند.", "Add names, products or jargon so they are transcribed the way you write them."),
            )
            shown.isEmpty() -> EmptyState(t("نتیجه‌ای پیدا نشد", "No matches"), t("هیچ واژه‌ای در واژه‌نامه‌تان با «${query.trim()}» جور نیست.", "Nothing in your dictionary matches \"${query.trim()}\"."))
            else -> Card(Modifier.fillMaxWidth()) {
                shown.forEachIndexed { index, term ->
                    if (index > 0) HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(term, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onTermsChange(ListEditing.removeTerm(terms, term)) }) {
                            Icon(Icons.Default.Delete, contentDescription = t("حذف $term", "Remove $term"), tint = Hd.colors.textSecondary)
                        }
                    }
                }
            }
        }
    }

    if (showAdd) AddWordDialog(
        existing = terms,
        onAdd = { onTermsChange(it); showAdd = false },
        onDismiss = { showAdd = false },
    )
    }
}

@Composable
fun AddWordDialog(existing: List<String>, onAdd: (List<String>) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val result = ListEditing.addTerm(existing, text)
    val error = (result as? EditResult.Rejected)?.reason?.takeIf { text.isNotBlank() }
    CompactDialog(
        title = t("افزودن واژه", "Add word"),
        confirmLabel = t("افزودن", "Add"),
        confirmEnabled = result is EditResult.Ok,
        onConfirm = { (result as? EditResult.Ok)?.let { onAdd(it.list) } },
        onDismiss = onDismiss,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(t("واژه یا نام", "Word or name")) },
            singleLine = true,
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth(),
            colors = themedFieldColors(),
        )
    }
}

/** Snippets: a short trigger phrase that expands to saved text when you say it. */
@Composable
fun SnippetsScreen(
    snippets: List<Snippet>,
    onSnippetsChange: (List<Snippet>) -> Unit,
    onBack: () -> Unit,
    initialQuery: String = "",
) {
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var dialogOpen by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Snippet?>(null) }
    val shown = ListEditing.filterSnippets(snippets, query)

    Box(Modifier.fillMaxSize()) {
    GlassScreen(
        title = t("متن‌های آماده", "Snippets"),
        onBack = onBack,
        floatingAction = { AddFab(onClick = { editing = null; dialogOpen = true }, contentDescription = t("افزودن متن آماده", "Add snippet")) },
    ) {
        Text(
            t("یک عبارت کوتاه بگویید تا TipVoice متن کامل را به‌جای آن تایپ کند.", "Say a short trigger phrase and TipVoice types the full text instead."),
            style = MaterialTheme.typography.bodyMedium,
            color = Hd.colors.textSecondary,
        )
        if (snippets.isNotEmpty()) SearchField(query, { query = it }, t("جستجوی متن‌های آماده", "Search snippets"))
        when {
            snippets.isEmpty() -> EmptyState(
                t("هنوز متن آماده‌ای نیست", "No snippets yet"),
                t("چیزهایی را که زیاد تایپ می‌کنید، مثل نشانی ایمیل یا امضای پایانی، ذخیره کنید و با صدا فعالشان کنید.", "Save things you type often, like an email address or a sign-off, and trigger them by voice."),
            )
            shown.isEmpty() -> EmptyState(t("نتیجه‌ای پیدا نشد", "No matches"), t("هیچ متن آماده‌ای با «${query.trim()}» جور نیست.", "No snippet matches \"${query.trim()}\"."))
            else -> Card(Modifier.fillMaxWidth()) {
                shown.forEachIndexed { index, snippet ->
                    if (index > 0) HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { editing = snippet; dialogOpen = true }
                            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(snippet.trigger, style = MaterialTheme.typography.titleMedium, color = Hd.colors.primary)
                            Text(
                                snippet.expansion,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Hd.colors.textSecondary,
                                maxLines = 2,
                            )
                        }
                        IconButton(onClick = { onSnippetsChange(ListEditing.removeSnippet(snippets, snippet)) }) {
                            Icon(Icons.Default.Delete, contentDescription = t("حذف ${snippet.trigger}", "Remove ${snippet.trigger}"), tint = Hd.colors.textSecondary)
                        }
                    }
                }
            }
        }
    }

    if (dialogOpen) SnippetDialog(
        snippets = snippets,
        editing = editing,
        onSave = { onSnippetsChange(it); dialogOpen = false },
        onDismiss = { dialogOpen = false },
    )
    }
}

@Composable
fun SnippetDialog(
    snippets: List<Snippet>,
    editing: Snippet?,
    onSave: (List<Snippet>) -> Unit,
    onDismiss: () -> Unit,
) {
    var trigger by remember { mutableStateOf(editing?.trigger.orEmpty()) }
    var expansion by remember { mutableStateOf(editing?.expansion.orEmpty()) }
    val result = ListEditing.saveSnippet(snippets, trigger, expansion, editing)
    val error = (result as? EditResult.Rejected)?.reason?.takeIf { trigger.isNotBlank() && expansion.isNotBlank() }
    CompactDialog(
        title = if (editing == null) t("افزودن متن آماده", "Add snippet") else t("ویرایش متن آماده", "Edit snippet"),
        confirmLabel = if (editing == null) t("افزودن", "Add") else t("ذخیره", "Save"),
        confirmEnabled = result is EditResult.Ok,
        onConfirm = { (result as? EditResult.Ok)?.let { onSave(it.list) } },
        onDismiss = onDismiss,
    ) {
        OutlinedTextField(
            value = trigger,
            onValueChange = { trigger = it },
            label = { Text(t("عبارت فعال‌ساز", "Trigger phrase")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = themedFieldColors(),
        )
        OutlinedTextField(
            value = expansion,
            onValueChange = { expansion = it },
            label = { Text(t("متنی که درج می‌شود", "Text to insert")) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
            colors = themedFieldColors(),
        )
    }
}
