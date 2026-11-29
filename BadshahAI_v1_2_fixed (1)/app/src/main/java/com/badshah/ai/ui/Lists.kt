package com.badshah.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.media.MediaPlayer
import java.io.File
import com.badshah.ai.core.Actions
import com.badshah.ai.core.Assistant
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private var vmPlayer: MediaPlayer? = null

private fun playVoicemail(path: String) {
    try {
        vmPlayer?.release()
        vmPlayer = MediaPlayer().apply {
            setDataSource(path)
            prepare()
            setOnCompletionListener { it.release(); vmPlayer = null }
            start()
        }
    } catch (e: Exception) { vmPlayer = null }
}

@Composable
fun ListScreen(kind: String, title: String, canAdd: Boolean = false, callback: Boolean = false) {
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    var rev by remember { mutableIntStateOf(0) }
    var add by remember { mutableStateOf("") }
    val list = remember(q, rev) { Assistant.store.list(kind, 200, q) }
    val fmt = remember { SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
        Row {
            TextButton(onClick = { Assistant.screen = "home" }) { Text("← Back") }
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(top = 10.dp))
            TextButton(onClick = {
                Assistant.store.clear(kind)
                if (kind == "chat") Assistant.chat.clear()
                rev++
            }) { Text("Clear all") }
        }
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search…") }, colors = glassFieldColors()
        )
        if (canAdd) {
            Row(Modifier.padding(vertical = 8.dp)) {
                OutlinedTextField(
                    value = add, onValueChange = { add = it }, singleLine = true,
                    modifier = Modifier.weight(1f), placeholder = { Text("Naya likhiye…") }, colors = glassFieldColors()
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (add.isNotBlank()) { Assistant.store.add(kind, kind, add.trim()); add = ""; rev++ }
                }) { Text("Add") }
            }
        }
        LazyColumn(Modifier.padding(top = 8.dp)) {
            items(list, key = { it.id }) { it ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).glass(16.dp).padding(12.dp)) {
                    val head = when (it.title) {
                        "user" -> "Aap"
                        "ai" -> "Badshah"
                        kind -> null
                        else -> it.title
                    }
                    if (head != null) Text(head, fontWeight = FontWeight.Bold, color = BColors.Saffron)
                    Text(if (callback) "Number: ${it.body}" else if (kind == "voicemail") "Voice message" else it.body, fontSize = 14.sp)
                    Text(fmt.format(Date(it.ts)), fontSize = 11.sp, color = BColors.Soft)
                    Row {
                        TextButton(onClick = {
                            if (kind == "voicemail") File(it.body).delete()
                            Assistant.store.delete(it.id); rev++
                        }) { Text("Delete") }
                        if (kind == "voicemail") TextButton(onClick = { playVoicemail(it.body) }) { Text("▶ Play") }
                        if (callback && it.body.isNotBlank()) TextButton(onClick = { Actions.call(ctx, it.body) }) { Text("Call back") }
                    }
                }
            }
        }
    }
}
