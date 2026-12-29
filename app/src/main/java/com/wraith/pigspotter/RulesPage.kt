package com.wraith.pigspotter

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun DisplaySettingsCard(
    oledBlack: Boolean,
    onToggleOledBlack: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, CRIMSON)
            .background(CARD_BG)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "> DISPLAY_THEME",
                color = CRIMSON_BRIGHT,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = if (oledBlack) "OLED Black (#000000) active" else "Dark Terminal (#101114) active",
                color = DIM,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "OLED BLACK",
                color = if (oledBlack) WHITE else DIM,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = oledBlack,
                onCheckedChange = onToggleOledBlack,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = WHITE,
                    checkedTrackColor = CRIMSON,
                    uncheckedThumbColor = DIM,
                    uncheckedTrackColor = CARD_ITEM_BG,
                    uncheckedBorderColor = BORDER
                )
            )
        }
    }
}

@Composable
fun KillSwitchSettingsCard(
    target: KillSwitchTarget,
    onSelectTarget: (KillSwitchTarget) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, CRIMSON)
            .background(CARD_BG)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = "> KILL_SWITCH",
            color = CRIMSON_BRIGHT,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = when (target) {
                KillSwitchTarget.NONE -> "Instantly closes PigSpotter"
                KillSwitchTarget.GOOGLE_MAPS -> "Closes PigSpotter & opens Google Maps"
                KillSwitchTarget.MAPQUEST -> "Closes PigSpotter & opens MapQuest"
            },
            color = DIM,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KillSwitchTarget.entries.forEach { option ->
                RuleChoiceButton(
                    label = option.label,
                    selected = target == option,
                    accent = CRIMSON_BRIGHT,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTarget(option) }
                )
            }
        }
    }
}

@Composable
fun WigleConfigCard(
    credentials: WigleCredentials,
    syncStatus: WigleSyncStatus,
    onSaveCredentials: (apiName: String, apiToken: String, encodedToken: String) -> Unit,
    onTestAuth: () -> Unit,
    onPullNearby: (force: Boolean) -> Unit,
    onClearCache: () -> Unit
) {
    var encodedToken by remember(credentials.encodedToken) { mutableStateOf(credentials.encodedToken) }
    var apiName by remember(credentials.apiName) { mutableStateOf(credentials.apiName) }
    var apiToken by remember(credentials.apiToken) { mutableStateOf(credentials.apiToken) }
    var savedBanner by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, if (expanded) MAGENTA else BORDER)
            .background(CARD_BG)
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "> DEBUG // WIGLE.NET_API",
                    color = if (expanded) MAGENTA_BRIGHT else DIM,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Debug only — entirely useless to app functionality",
                    color = DIM,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Text(
                text = if (expanded) "[-]" else "[+]",
                color = if (expanded) MAGENTA_BRIGHT else DIM,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(start = 8.dp)
            )
        }

        if (expanded) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, BORDER)
                    .background(CARD_ITEM_BG)
                    .padding(8.dp)
            ) {
                Text(
                    text = "DEBUG ONLY: WiGLE integration is entirely useless to the actual functionality of the app and does not change the way the app works.",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Paste \"Encoded for use\" (or \"Authorization: Basic ...\") OR enter API Name & API Token below.",
                color = DIM,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = encodedToken,
            onValueChange = {
                encodedToken = it
                savedBanner = false
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            label = {
                Text(
                    "Encoded for use (Base64 / Basic ...)",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = WHITE,
                unfocusedTextColor = WHITE,
                focusedBorderColor = CRIMSON_BRIGHT,
                unfocusedBorderColor = BORDER,
                focusedLabelColor = CRIMSON_BRIGHT,
                unfocusedLabelColor = DIM,
                cursorColor = CRIMSON_BRIGHT
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "— OR API NAME + API TOKEN —",
            color = DIM,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(6.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = apiName,
                onValueChange = {
                    apiName = it
                    savedBanner = false
                },
                singleLine = true,
                label = { Text("API Name (AID...)", fontFamily = FontFamily.Monospace, fontSize = 10.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = WHITE,
                    unfocusedTextColor = WHITE,
                    focusedBorderColor = CRIMSON_BRIGHT,
                    unfocusedBorderColor = BORDER,
                    focusedLabelColor = CRIMSON_BRIGHT,
                    unfocusedLabelColor = DIM,
                    cursorColor = CRIMSON_BRIGHT
                ),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = apiToken,
                onValueChange = {
                    apiToken = it
                    savedBanner = false
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text("API Token", fontFamily = FontFamily.Monospace, fontSize = 10.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = WHITE,
                    unfocusedTextColor = WHITE,
                    focusedBorderColor = CRIMSON_BRIGHT,
                    unfocusedBorderColor = BORDER,
                    focusedLabelColor = CRIMSON_BRIGHT,
                    unfocusedLabelColor = DIM,
                    cursorColor = CRIMSON_BRIGHT
                ),
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = {
                    onSaveCredentials(apiName, apiToken, encodedToken)
                    savedBanner = true
                },
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VIOLET),
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Text(
                    text = if (savedBanner) "SAVED" else "SAVE",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Button(
                onClick = {
                    onSaveCredentials(apiName, apiToken, encodedToken)
                    onTestAuth()
                },
                enabled = !syncStatus.isLoading,
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MAGENTA),
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Text(
                    text = "TEST AUTH",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Button(
                onClick = {
                    onSaveCredentials(apiName, apiToken, encodedToken)
                    onPullNearby(false)
                },
                enabled = !syncStatus.isLoading,
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CRIMSON),
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Text(
                    text = if (syncStatus.isLoading) "WAIT..." else "PULL AREA",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = {
                    onSaveCredentials(apiName, apiToken, encodedToken)
                    onPullNearby(true)
                },
                enabled = !syncStatus.isLoading,
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VIOLET),
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
            ) {
                Text(
                    text = "FORCE PULL",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Button(
                onClick = onClearCache,
                enabled = !syncStatus.isLoading && (syncStatus.wifiCount > 0 || syncStatus.bleCount > 0),
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BORDER),
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
            ) {
                Text(
                    text = "CLEAR CACHE",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        val statusLine = when {
            syncStatus.error != null -> syncStatus.error
            syncStatus.infoMessage != null -> syncStatus.infoMessage
            syncStatus.lastSyncMs > 0L ->
                "WiGLE cached: ${syncStatus.wifiCount} Wi-Fi • ${syncStatus.bleCount} BLE"
            syncStatus.verifiedUser != null ->
                "Verified WiGLE user: ${syncStatus.verifiedUser}"
            else -> null
        }
            if (statusLine != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "> $statusLine",
                    color = if (syncStatus.error != null) CRIMSON_BRIGHT else MAGENTA_BRIGHT,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
fun IntelRepoCard(
    syncStatus: RepoSyncStatus,
    onSyncNow: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, BORDER)
            .background(CARD_BG)
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "> PUBLIC_OUI_&_BLE_REPOS",
                color = VIOLET_BRIGHT,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = if (syncStatus.isSyncing) {
                    "Syncing Wireshark & Nordic repos..."
                } else {
                    "${syncStatus.ouiCount} OUIs • ${syncStatus.bleCompanyCount} BLE IDs • ${syncStatus.bleServiceCount} UUIDs"
                },
                color = if (syncStatus.error != null && syncStatus.ouiCount == 0) CRIMSON_BRIGHT else DIM,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Button(
            onClick = onSyncNow,
            enabled = !syncStatus.isSyncing,
            shape = RoundedCornerShape(2.dp),
            colors = ButtonDefaults.buttonColors(containerColor = CRIMSON),
            modifier = Modifier.height(42.dp)
        ) {
            Text(
                text = if (syncStatus.isSyncing) "..." else "SYNC",
                color = WHITE,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
fun RulesPage(
    rules: List<SignalRule>,
    onAddRule: (SignalRule) -> Unit,
    onToggleRule: (String) -> Unit,
    onDeleteRule: (String) -> Unit,
    onUpdateRuleSound: (ruleId: String, soundId: String, soundLabel: String) -> Unit,
    onToggleRepeatMode: (ruleId: String) -> Unit,
    onPickCustomSound: (onPicked: (soundId: String, soundLabel: String) -> Unit) -> Unit,
    onTestSound: (String) -> Unit
) {
    var matchType by remember { mutableStateOf(RuleMatchType.CLASSIFICATION) }
    var pattern by remember { mutableStateOf("ALPR / Flock Camera") }
    var action by remember { mutableStateOf(RuleAction.ALERT_SOUND) }
    var repeatMode by remember { mutableStateOf(AlertRepeatMode.ONCE) }
    var selectedSoundId by remember { mutableStateOf("uniden_alert_1") }
    var selectedSoundLabel by remember { mutableStateOf("Alert 1") }
    var soundMenuExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Add New Rule Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, CRIMSON)
                .background(CARD_BG)
                .padding(10.dp)
        ) {
            Text(
                text = "> NEW_SIGNAL_RULE",
                color = CRIMSON_BRIGHT,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Match Type selector
            Text(
                text = "MATCH BY",
                color = DIM,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RuleChoiceButton(
                    label = "CLASSIFICATION",
                    selected = matchType == RuleMatchType.CLASSIFICATION,
                    accent = CRIMSON_BRIGHT,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        matchType = RuleMatchType.CLASSIFICATION
                        if (pattern.isBlank()) pattern = SoundCatalog.knownClassifications.first()
                    }
                )
                RuleChoiceButton(
                    label = "UNIQUE ID",
                    selected = matchType == RuleMatchType.UNIQUE_ID,
                    accent = CRIMSON_BRIGHT,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        matchType = RuleMatchType.UNIQUE_ID
                        if (pattern in SoundCatalog.knownClassifications) pattern = ""
                    }
                )
                RuleChoiceButton(
                    label = "GENERAL ID",
                    selected = matchType == RuleMatchType.GENERAL_ID,
                    accent = CRIMSON_BRIGHT,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        matchType = RuleMatchType.GENERAL_ID
                        if (pattern in SoundCatalog.knownClassifications) pattern = ""
                    }
                )
            }

            if (matchType == RuleMatchType.CLASSIFICATION) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SoundCatalog.knownClassifications.forEach { cls ->
                        val isSelected = pattern.equals(cls, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .border(1.dp, if (isSelected) MAGENTA_BRIGHT else BORDER)
                                .background(if (isSelected) MAGENTA.copy(alpha = 0.24f) else CARD_ITEM_BG)
                                .clickable { pattern = cls }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = cls,
                                color = if (isSelected) MAGENTA_BRIGHT else WHITE,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = pattern,
                onValueChange = { pattern = it },
                singleLine = true,
                label = {
                    Text(
                        text = when (matchType) {
                            RuleMatchType.CLASSIFICATION -> "Classification (e.g. Apple Device)"
                            RuleMatchType.UNIQUE_ID -> "MAC / BSSID, OUI, or Exact Name"
                            RuleMatchType.GENERAL_ID -> "General keyword (SSID, Vendor, Band)"
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = WHITE,
                    unfocusedTextColor = WHITE,
                    focusedBorderColor = CRIMSON_BRIGHT,
                    unfocusedBorderColor = BORDER,
                    focusedLabelColor = CRIMSON_BRIGHT,
                    unfocusedLabelColor = DIM,
                    cursorColor = CRIMSON_BRIGHT
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Action selector
            Text(
                text = "ACTION",
                color = DIM,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RuleChoiceButton(
                    label = "FLAG + SOUND",
                    selected = action == RuleAction.ALERT_SOUND,
                    accent = CRIMSON_BRIGHT,
                    modifier = Modifier.weight(1f),
                    onClick = { action = RuleAction.ALERT_SOUND }
                )
                RuleChoiceButton(
                    label = "HIDE SIGNAL",
                    selected = action == RuleAction.HIDE,
                    accent = VIOLET_BRIGHT,
                    modifier = Modifier.weight(1f),
                    onClick = { action = RuleAction.HIDE }
                )
            }

            if (action == RuleAction.ALERT_SOUND) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "ALERT SOUND",
                    color = DIM,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MAGENTA)
                                .background(CARD_ITEM_BG)
                                .clickable { soundMenuExpanded = true }
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = "$selectedSoundLabel  ▼",
                                color = WHITE,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        DropdownMenu(
                            expanded = soundMenuExpanded,
                            onDismissRequest = { soundMenuExpanded = false },
                            modifier = Modifier
                                .background(CARD_BG)
                                .heightIn(max = 300.dp)
                        ) {
                            SoundCatalog.builtinSounds.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.label,
                                            color = WHITE,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    },
                                    onClick = {
                                        selectedSoundId = option.id
                                        selectedSoundLabel = option.label
                                        soundMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { onTestSound(selectedSoundId) },
                        shape = RoundedCornerShape(2.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MAGENTA),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text(
                            text = "▶ TEST",
                            color = WHITE,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Button(
                        onClick = {
                            onPickCustomSound { id, label ->
                                selectedSoundId = id
                                selectedSoundLabel = label
                            }
                        },
                        shape = RoundedCornerShape(2.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VIOLET),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text(
                            text = "CUSTOM",
                            color = WHITE,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "PLAY MODE",
                    color = DIM,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RuleChoiceButton(
                        label = "PLAY ONCE",
                        selected = repeatMode == AlertRepeatMode.ONCE,
                        accent = MAGENTA_BRIGHT,
                        modifier = Modifier.weight(1f),
                        onClick = { repeatMode = AlertRepeatMode.ONCE }
                    )
                    RuleChoiceButton(
                        label = "EVERY SWEEP",
                        selected = repeatMode == AlertRepeatMode.EVERY_SWEEP,
                        accent = VIOLET_BRIGHT,
                        modifier = Modifier.weight(1f),
                        onClick = { repeatMode = AlertRepeatMode.EVERY_SWEEP }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    val trimmed = pattern.trim()
                    if (trimmed.isNotEmpty()) {
                        onAddRule(
                            SignalRule(
                                matchType = matchType,
                                pattern = trimmed,
                                action = action,
                                soundId = selectedSoundId,
                                soundLabel = selectedSoundLabel,
                                repeatMode = repeatMode
                            )
                        )
                        if (matchType != RuleMatchType.CLASSIFICATION) {
                            pattern = ""
                        }
                    }
                },
                enabled = pattern.isNotBlank(),
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CRIMSON),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Text(
                    text = "ADD RULE",
                    color = WHITE,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Active Rules List
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, BORDER)
                .background(CARD_BG)
                .padding(10.dp)
        ) {
            Text(
                text = "> ACTIVE_RULES (${rules.size})",
                color = CRIMSON_BRIGHT,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (rules.isEmpty()) {
                Text(
                    text = "No rules configured. Add a rule above to hide signals or trigger custom Uniden alerts.",
                    color = DIM,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            } else {
                rules.forEach { rule ->
                    RuleItemCard(
                        rule = rule,
                        onToggle = { onToggleRule(rule.id) },
                        onDelete = { onDeleteRule(rule.id) },
                        onUpdateSound = { id, label -> onUpdateRuleSound(rule.id, id, label) },
                        onToggleRepeatMode = { onToggleRepeatMode(rule.id) },
                        onPickCustomSound = onPickCustomSound,
                        onTestSound = onTestSound
                    )
                }
            }
        }
    }
}

@Composable
private fun RuleChoiceButton(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .border(1.dp, if (selected) accent else BORDER)
            .background(if (selected) accent.copy(alpha = 0.2f) else CARD_ITEM_BG)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else DIM,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun RuleItemCard(
    rule: SignalRule,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onUpdateSound: (soundId: String, soundLabel: String) -> Unit,
    onToggleRepeatMode: () -> Unit,
    onPickCustomSound: (onPicked: (soundId: String, soundLabel: String) -> Unit) -> Unit,
    onTestSound: (String) -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val borderColor = when {
        !rule.enabled -> BORDER
        rule.action == RuleAction.ALERT_SOUND -> CRIMSON
        else -> VIOLET
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        shape = RoundedCornerShape(2.dp),
        colors = CardDefaults.cardColors(containerColor = CARD_ITEM_BG),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (rule.matchType) {
                            RuleMatchType.CLASSIFICATION -> "CLASSIFICATION"
                            RuleMatchType.UNIQUE_ID -> "UNIQUE ID"
                            RuleMatchType.GENERAL_ID -> "GENERAL ID"
                        },
                        color = DIM,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = rule.pattern,
                        color = if (rule.enabled) WHITE else DIM,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = { onToggle() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = WHITE,
                        checkedTrackColor = CRIMSON,
                        uncheckedThumbColor = DIM,
                        uncheckedTrackColor = CARD_BG,
                        uncheckedBorderColor = BORDER
                    )
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (rule.action == RuleAction.HIDE) {
                    Text(
                        text = "ACTION: HIDE FROM RADAR & LISTS",
                        color = VIOLET_BRIGHT,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Box(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SOUND: ${rule.soundLabel} ▼",
                            color = CRIMSON_BRIGHT,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .clickable { menuExpanded = true }
                                .padding(vertical = 4.dp)
                        )
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            modifier = Modifier
                                .background(CARD_BG)
                                .heightIn(max = 280.dp)
                        ) {
                            SoundCatalog.builtinSounds.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.label,
                                            color = WHITE,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    },
                                    onClick = {
                                        onUpdateSound(option.id, option.label)
                                        menuExpanded = false
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Pick Custom Audio File...",
                                        color = MAGENTA_BRIGHT,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onPickCustomSound(onUpdateSound)
                                }
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .border(
                                1.dp,
                                if (rule.repeatMode == AlertRepeatMode.EVERY_SWEEP) VIOLET_BRIGHT else MAGENTA_BRIGHT
                            )
                            .clickable(onClick = onToggleRepeatMode)
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (rule.repeatMode == AlertRepeatMode.EVERY_SWEEP) {
                                "EVERY SWEEP"
                            } else {
                                "ONCE"
                            },
                            color = if (rule.repeatMode == AlertRepeatMode.EVERY_SWEEP) VIOLET_BRIGHT else MAGENTA_BRIGHT,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    IconButton(
                        onClick = { onTestSound(rule.soundId) },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Text(
                            text = "▶",
                            color = MAGENTA_BRIGHT,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                TextButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text(
                        text = "DELETE",
                        color = DIM,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}
