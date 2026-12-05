package org.aegisshield

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.aegisshield.core.DomainTrie
import org.aegisshield.core.BandwidthEstimate
import org.aegisshield.core.SafePattern
import org.aegisshield.data.DomainRule
import org.aegisshield.data.CustomFilter
import org.aegisshield.data.ShieldDao
import org.aegisshield.data.ShieldSettings
import org.aegisshield.service.AegisVpnService
import org.aegisshield.service.DeviceSettings
import org.aegisshield.ui.ShieldTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var dao: ShieldDao
    @Inject lateinit var settings: DataStore<ShieldSettings>
    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) startProtection()
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { ShieldTheme { Screen() } }
    }

    private fun startProtection() = ContextCompat.startForegroundService(this, Intent(this, AegisVpnService::class.java))
    private fun setProtection(enabled: Boolean) {
        if (!enabled) {
            startService(Intent(this, AegisVpnService::class.java).setAction(AegisVpnService.ACTION_STOP))
        } else {
            val intent = VpnService.prepare(this)
            if (intent == null) startProtection() else vpnPermission.launch(intent)
        }
    }
    private fun open(intent: Intent) {
        try { startActivity(intent) } catch (_: ActivityNotFoundException) { }
    }

    @Composable
    private fun Screen() {
        var showSettings by remember { mutableStateOf(false) }
        val active by AegisVpnService.active.collectAsState()
        val blocked by remember { dao.count("blocked") }.collectAsStateWithLifecycle(initialValue = 0)
        val flagged by remember { dao.count("flagged") }.collectAsStateWithLifecycle(initialValue = 0)
        val blockedTotal by remember { dao.blockedTotal() }.collectAsStateWithLifecycle(initialValue = 0L)
        val filters by remember { dao.filters() }.collectAsStateWithLifecycle(initialValue = emptyList())
        val config by settings.data.collectAsStateWithLifecycle(initialValue = ShieldSettings.getDefaultInstance())
        val rules by remember { dao.rules() }.collectAsStateWithLifecycle(initialValue = emptyList())
        val events by remember { dao.events() }.collectAsStateWithLifecycle(initialValue = emptyList())
        val scope = rememberCoroutineScope()
        Scaffold { padding ->
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!showSettings) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.protection), style = MaterialTheme.typography.titleMedium)
                            Switch(checked = active, onCheckedChange = ::setProtection)
                        }
                    }
                    Counter(R.string.blocked_requests, blocked.toString())
                    Counter(R.string.flagged_links, flagged.toString())
                    Counter(R.string.saved_bandwidth, Formatter.formatShortFileSize(this@MainActivity, BandwidthEstimate.fromBlockedCount(blockedTotal)))
                    Text(stringResource(R.string.bandwidth_estimate_note), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.disclaimer), style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { showSettings = true }) { Text(stringResource(R.string.settings)) }
                } else {
                    TextButton(onClick = { showSettings = false }) { Text(stringResource(R.string.back)) }
                    Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.advanced_mode))
                            Text(stringResource(R.string.advanced_description), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(config.advancedMode, onCheckedChange = { enabled ->
                            scope.launch { settings.updateData { it.toBuilder().setAdvancedMode(enabled).build() } }
                        })
                    }
                    TextButton(onClick = { open(DeviceSettings.notificationAccess()) }) { Text(stringResource(R.string.notification_access)) }
                    TextButton(onClick = { open(DeviceSettings.battery()) }) { Text(stringResource(R.string.battery_settings)) }
                    DeviceSettings.autostart(this@MainActivity)?.let { intent ->
                        TextButton(onClick = { open(intent) }) { Text(stringResource(R.string.autostart_settings)) }
                    }
                    TextButton(onClick = { open(DeviceSettings.appInfo(this@MainActivity)) }) { Text(stringResource(R.string.app_settings)) }
                    val warning = stringResource(R.string.share_text)
                    val shareTitle = stringResource(R.string.share_title)
                    TextButton(onClick = {
                        open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, warning), shareTitle))
                    }) { Text(stringResource(R.string.share_warning)) }
                    if (config.advancedMode) {
                        HorizontalDivider()
                        Text(stringResource(R.string.domain_rules), style = MaterialTheme.typography.titleMedium)
                        var domain by remember { mutableStateOf("") }
                        var invalid by remember { mutableStateOf(false) }
                        OutlinedTextField(domain, { domain = it; invalid = false }, label = { Text(stringResource(R.string.domain_hint)) }, isError = invalid, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (invalid) Text(stringResource(R.string.invalid_domain), color = MaterialTheme.colorScheme.error)
                        Button(onClick = {
                            val normalized = DomainTrie.normalize(domain)
                            if (normalized == null || !normalized.contains('.') || rules.size >= 4096) invalid = true
                            else { scope.launch { dao.addRule(DomainRule(normalized)) }; domain = "" }
                        }) { Text(stringResource(R.string.add)) }
                        rules.forEach { rule ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(rule, Modifier.weight(1f))
                                TextButton(onClick = { scope.launch { dao.removeRule(rule) } }) { Text(stringResource(R.string.remove)) }
                            }
                        }
                        HorizontalDivider()
                        Text(stringResource(R.string.allow_rules), style = MaterialTheme.typography.titleMedium)
                        var allowed by remember { mutableStateOf("") }
                        var invalidAllowed by remember { mutableStateOf(false) }
                        OutlinedTextField(allowed, { allowed = it; invalidAllowed = false }, label = { Text(stringResource(R.string.domain_hint)) }, isError = invalidAllowed, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (invalidAllowed) Text(stringResource(R.string.invalid_domain), color = MaterialTheme.colorScheme.error)
                        Button(onClick = {
                            val normalized = DomainTrie.normalize(allowed)
                            if (normalized == null || !normalized.contains('.') || filters.count { it.kind == "allow" } >= 4096) invalidAllowed = true
                            else { scope.launch { dao.addFilter(CustomFilter("allow", normalized)) }; allowed = "" }
                        }) { Text(stringResource(R.string.add)) }
                        filters.filter { it.kind == "allow" }.forEach { filter ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(filter.value, Modifier.weight(1f))
                                TextButton(onClick = { scope.launch { dao.removeFilter(filter.kind, filter.value) } }) { Text(stringResource(R.string.remove)) }
                            }
                        }
                        HorizontalDivider()
                        Text(stringResource(R.string.regex_rules), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.regex_description), style = MaterialTheme.typography.bodySmall)
                        var expression by remember { mutableStateOf("") }
                        var invalidExpression by remember { mutableStateOf(false) }
                        OutlinedTextField(expression, { expression = it; invalidExpression = false }, label = { Text(stringResource(R.string.regex_hint)) }, isError = invalidExpression, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (invalidExpression) Text(stringResource(R.string.invalid_regex), color = MaterialTheme.colorScheme.error)
                        Button(onClick = {
                            val valid = filters.count { it.kind == "regex" } < SafePattern.MAX_PATTERNS &&
                                runCatching { SafePattern.compile(expression) }.isSuccess
                            if (!valid) invalidExpression = true
                            else { scope.launch { dao.addFilter(CustomFilter("regex", expression)) }; expression = "" }
                        }) { Text(stringResource(R.string.add)) }
                        filters.filter { it.kind == "regex" }.forEach { filter ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(filter.value, Modifier.weight(1f))
                                TextButton(onClick = { scope.launch { dao.removeFilter(filter.kind, filter.value) } }) { Text(stringResource(R.string.remove)) }
                            }
                        }
                        HorizontalDivider()
                        Text(stringResource(R.string.excluded_apps), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.excluded_note), style = MaterialTheme.typography.bodySmall)
                        var packageName by remember { mutableStateOf("") }
                        OutlinedTextField(packageName, { packageName = it }, label = { Text(stringResource(R.string.package_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            val value = packageName.trim()
                            if (value.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))) {
                                scope.launch { settings.updateData { if (value in it.excludedAppsList) it else it.toBuilder().addExcludedApps(value).build() } }
                                packageName = ""
                            }
                        }) { Text(stringResource(R.string.add)) }
                        config.excludedAppsList.forEach { name ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(name, Modifier.weight(1f))
                                TextButton(onClick = { scope.launch { settings.updateData { current -> current.toBuilder().clearExcludedApps().addAllExcludedApps(current.excludedAppsList.filterNot { it == name }).build() } } }) { Text(stringResource(R.string.remove)) }
                            }
                        }
                        HorizontalDivider()
                        Text(stringResource(R.string.recent_events), style = MaterialTheme.typography.titleMedium)
                        if (events.isEmpty()) Text(stringResource(R.string.empty_events))
                        events.forEach { event ->
                            Text(if (event.detail.isEmpty()) stringResource(R.string.alert_title) else event.detail)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Counter(label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(label))
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
