package ru.kgcollege.shoulder.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import ru.kgcollege.shoulder.LocalRepository
import ru.kgcollege.shoulder.BuildConfig
import ru.kgcollege.shoulder.R
import ru.kgcollege.shoulder.data.CalendarSync
import ru.kgcollege.shoulder.data.HistoryWeekEntity
import ru.kgcollege.shoulder.data.LessonDto
import ru.kgcollege.shoulder.data.ScheduleTarget
import ru.kgcollege.shoulder.data.ScheduleTargetKind
import ru.kgcollege.shoulder.data.UserProfileEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Brand = Color(0xFF004CE0)
private val Background = Color(0xFFF2F2F7)
private val Secondary = Color(0xFF8E8E93)
private val Ink = Color(0xFF17191D)
private const val PRIVACY_POLICY_VERSION = "2026-12-02"
private const val PRIVACY_POLICY_URL = "https://malerupt.github.io/schedule-privacy-policy/"

private enum class Screen { PERSONAL, GROUPS, GROUP_EDIT, SEARCH, SEARCH_SCHEDULE, HISTORY, SETTINGS }
private enum class Category(val title: String) { TEACHERS("Сотрудники"), ROOMS("Кабинеты"), GROUPS("Группы") }

@Composable
private fun CategoryTabs(selected: Category, onSelect: (Category) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Category.entries.forEach { category ->
            Column(Modifier.weight(1f).clickable { onSelect(category) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(category.title, Modifier.padding(vertical = 10.dp), color = if (category == selected) Brand else Secondary, fontSize = 12.sp, fontWeight = if (category == selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                Box(Modifier.fillMaxWidth().height(2.dp).background(if (category == selected) Brand else Color.Transparent))
            }
        }
    }
}

@Composable
private fun OfflineBadge() {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.WifiOff, null, tint = Brand, modifier = Modifier.size(14.dp))
        Text("Без интернета · данные из БД", Modifier.padding(start = 6.dp), color = Brand, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ScheduleApp() {
    val repo = LocalRepository.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<UserProfileEntity?>(null) }
    var initialized by remember { mutableStateOf(false) }
    var onboarding by remember { mutableIntStateOf(0) }
    var role by remember { mutableStateOf("Преподаватель") }
    var selectedName by remember { mutableStateOf("") }
    var choices by remember { mutableStateOf<List<String>>(emptyList()) }
    var choicesLoading by remember { mutableStateOf(false) }
    var choicesError by remember { mutableStateOf<String?>(null) }
    var choicesRetry by remember { mutableIntStateOf(0) }
    var screen by remember { mutableStateOf(Screen.PERSONAL) }
    var priorScreen by remember { mutableStateOf(Screen.SEARCH) }
    var searchTarget by remember { mutableStateOf<ScheduleTarget?>(null) }
    var category by remember { mutableStateOf(Category.TEACHERS) }
    var query by remember { mutableStateOf("") }
    var building by remember { mutableIntStateOf(1) }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }
    var activeGroup by remember { mutableStateOf("") }
    var draftGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    var allGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    var offlineMode by remember { mutableStateOf(repo.offlineMode) }
    var privacyLoaded by remember { mutableStateOf(false) }
    var policyAcknowledged by remember { mutableStateOf(false) }
    var privacyAccepted by remember { mutableStateOf(false) }
    var calendarReady by remember { mutableStateOf(false) }
    var permissionRevision by remember { mutableIntStateOf(0) }
    var pendingCalendarLessons by remember { mutableStateOf<Pair<List<LessonDto>, String>?>(null) }
    val calendarPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        calendarReady = true
        permissionRevision++
        if (result.values.all { it } && pendingCalendarLessons != null) {
            val pending = pendingCalendarLessons
            pendingCalendarLessons = null
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { CalendarSync.sync(context, pending!!.first, pending.second) } }
                    .onFailure { Toast.makeText(context, it.message ?: "Не удалось обновить календарь", Toast.LENGTH_LONG).show() }
            }
        }
    }
    val syncCalendar: (List<LessonDto>, String) -> Unit = { rows, ownerKey ->
        if (!CalendarSync.hasPermission(context)) {
            pendingCalendarLessons = rows to ownerKey
            calendarPermissionLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        } else scope.launch {
            runCatching { withContext(Dispatchers.IO) { CalendarSync.sync(context, rows, ownerKey) } }
                .onFailure { Toast.makeText(context, it.message ?: "Не удалось обновить календарь", Toast.LENGTH_LONG).show() }
        }
    }

    LaunchedEffect(Unit) {
        val privacyPrefs = context.getSharedPreferences("shoulder_privacy", 0)
        policyAcknowledged = privacyPrefs.getString("policy_version", null) == PRIVACY_POLICY_VERSION
        privacyAccepted = policyAcknowledged && privacyPrefs.getString("consent_version", null) == PRIVACY_POLICY_VERSION
        privacyLoaded = true
        profile = repo.profile.first()
        initialized = true
        if (profile != null) onboarding = 3
    }
    LaunchedEffect(initialized, privacyAccepted) {
        if (!initialized || !privacyAccepted) return@LaunchedEffect
        repo.archiveExpiredWeeks()
        val prefs = context.getSharedPreferences("shoulder_permissions", 0)
        val alreadyAsked = prefs.getBoolean("calendar_requested", false)
        if (!alreadyAsked && !CalendarSync.hasPermission(context)) {
            prefs.edit().putBoolean("calendar_requested", true).apply()
            calendarPermissionLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        } else calendarReady = true
    }
    LaunchedEffect(onboarding, role, privacyAccepted, choicesRetry) {
        if (!privacyAccepted) return@LaunchedEffect
        if (onboarding == 2) {
            choicesLoading = true
            choicesError = null
            try {
                val loaded = withContext(Dispatchers.IO) {
                    if (role == "Преподаватель") repo.teachers() else repo.availableGroups()
                }.distinct()
                choices = loaded
                if (selectedName !in loaded) selectedName = ""
                if (loaded.isEmpty()) choicesError = "Сервер вернул пустой список. Попробуйте загрузить ещё раз."
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                choices = emptyList()
                choicesError = error.message?.takeIf { it.isNotBlank() }
                    ?: "Не удалось прочитать список с сервера. Проверьте подключение и повторите загрузку."
            } finally {
                choicesLoading = false
            }
        }
    }
    LaunchedEffect(category, building, privacyAccepted) {
        if (!privacyAccepted) return@LaunchedEffect
        if (screen == Screen.SEARCH) {
            runCatching {
                when (category) {
                    Category.TEACHERS -> repo.teachers()
                    Category.GROUPS -> repo.availableGroups()
                    Category.ROOMS -> repo.classrooms(building).map { it.name }
                }
            }.onSuccess { results = it.distinct() }.onFailure { results = emptyList() }
        }
    }
    LaunchedEffect(screen, privacyAccepted) {
        if (!privacyAccepted) return@LaunchedEffect
        if (screen == Screen.GROUP_EDIT) {
            draftGroups = repo.groups.first().map { it.name }
            allGroups = runCatching { repo.availableGroups() }.getOrDefault(emptyList())
        }
    }

    if (!initialized || !privacyLoaded) {
        SplashScreen()
        return
    }
    if (!privacyAccepted) {
        PrivacyGate(
            policyText = remember { context.assets.open("privacy_policy.txt").bufferedReader().use { it.readText() } },
            consentText = remember { context.assets.open("personal_data_consent.txt").bufferedReader().use { it.readText() } },
            policyAlreadyAcknowledged = policyAcknowledged,
            onAcknowledgePolicy = {
                context.getSharedPreferences("shoulder_privacy", 0).edit()
                    .putString("policy_version", PRIVACY_POLICY_VERSION)
                    .putLong("policy_accepted_at", System.currentTimeMillis()).apply()
                policyAcknowledged = true
            },
            onGiveConsent = {
                context.getSharedPreferences("shoulder_privacy", 0).edit()
                    .putString("consent_version", PRIVACY_POLICY_VERSION)
                    .putLong("personal_data_consent_at", System.currentTimeMillis()).apply()
                privacyAccepted = true
            }
        )
        return
    }
    if (!calendarReady) {
        Box(Modifier.fillMaxSize().background(Color.White), Alignment.Center) { CircularProgressIndicator(color = Brand) }
        return
    }
    if (onboarding < 3) {
        OnboardingScreen(
            step = onboarding, role = role, selectedName = selectedName, choices = choices,
            choicesLoading = choicesLoading, choicesError = choicesError,
            onRetryChoices = { choicesRetry++ },
            onRole = { role = it; selectedName = ""; choices = emptyList(); choicesError = null }, onName = { selectedName = it },
            onContinue = {
                if (onboarding < 2) onboarding++
                else if (selectedName.isNotBlank()) scope.launch {
                    repo.saveProfile(role, selectedName)
                    profile = UserProfileEntity(role = role, selectedName = selectedName)
                    onboarding = 3
                    screen = Screen.PERSONAL
                }
            }
        )
        return
    }

    Scaffold(
        containerColor = Background,
        bottomBar = {
            if (screen in listOf(Screen.PERSONAL, Screen.GROUPS, Screen.HISTORY, Screen.SETTINGS)) {
                BottomBar(screen, profile?.role == "Преподаватель", onSelect = { screen = it }, onSearch = { screen = Screen.SEARCH })
            } else if (screen == Screen.GROUP_EDIT || screen == Screen.SEARCH || screen == Screen.SEARCH_SCHEDULE) {
                BottomBar(screen, profile?.role == "Преподаватель", onSelect = { screen = it }, onSearch = { screen = Screen.SEARCH })
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (screen) {
                Screen.PERSONAL -> ScheduleScreen(
                    title = "Моё расписание", subtitle = profile?.selectedName.orEmpty(),
                    profile = profile, group = null,
                    onHistory = { screen = Screen.HISTORY }, onSettings = { screen = Screen.SETTINGS }, onCalendarSync = syncCalendar, syncToCalendar = true
                )
                Screen.GROUPS -> {
                    if (profile?.role != "Преподаватель") { screen = Screen.PERSONAL; return@Box }
                    val saved by repo.groups.collectAsState(initial = emptyList())
                    if (activeGroup !in saved.map { it.name }) activeGroup = saved.firstOrNull()?.name.orEmpty()
                    GroupScheduleScreen(
                        profile = profile, groups = saved.map { it.name }, active = activeGroup,
                        onSelect = { activeGroup = it }, onEdit = { screen = Screen.GROUP_EDIT },
                        onSettings = { screen = Screen.SETTINGS }, onCalendarSync = syncCalendar
                    )
                }
                Screen.GROUP_EDIT -> GroupEditorScreen(
                    profile = profile, groups = draftGroups, choices = allGroups,
                    onAdd = { group -> if (group !in draftGroups && draftGroups.size < 3) draftGroups = draftGroups + group },
                    onRemove = { draftGroups = draftGroups - it },
                    onSave = { scope.launch { repo.saveGroups(draftGroups.take(3)); screen = Screen.GROUPS } },
                    onCancel = { screen = Screen.GROUPS }
                )
                Screen.SEARCH -> SearchScreen(
                    category = category, query = query, building = building, results = results, offlineMode = offlineMode,
                    onCategory = { category = it }, onQuery = { query = it }, onBuilding = { building = it },
                    onSelect = { value ->
                        searchTarget = when (category) {
                            Category.TEACHERS -> ScheduleTarget(ScheduleTargetKind.TEACHER, value)
                            Category.GROUPS -> ScheduleTarget(ScheduleTargetKind.GROUP, value)
                            Category.ROOMS -> ScheduleTarget(ScheduleTargetKind.CLASSROOM, value, building)
                        }
                        priorScreen = Screen.SEARCH
                        screen = Screen.SEARCH_SCHEDULE
                    }
                )
                Screen.SEARCH_SCHEDULE -> ScheduleScreen(
                    title = "Поиск", subtitle = searchTarget?.displayName.orEmpty(), profile = profile, group = null, target = searchTarget,
                    onBack = { screen = priorScreen }, onSettings = { screen = Screen.SETTINGS }, onCalendarSync = syncCalendar
                )
                Screen.HISTORY -> HistoryScreen(profile, repo, onBack = { screen = Screen.PERSONAL })
                Screen.SETTINGS -> SettingsScreen(
                    profile = profile,
                    onBack = { screen = Screen.PERSONAL },
                    calendarAllowed = (permissionRevision >= 0) && CalendarSync.hasPermission(context),
                    onCalendarPermission = { pendingCalendarLessons = null; calendarPermissionLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) },
                    offlineMode = offlineMode,
                    onOfflineMode = { enabled ->
                        offlineMode = enabled
                        repo.offlineMode = enabled
                        context.getSharedPreferences("shoulder_debug", 0).edit().putBoolean("offline_mode", enabled).apply()
                    },
                    onReset = {
                        scope.launch {
                            repo.reset()
                            CalendarSync.deleteScheduleCalendar(context)
                            repo.offlineMode = false
                            context.getSharedPreferences("shoulder_debug", 0).edit().putBoolean("offline_mode", false).apply()
                            context.getSharedPreferences("shoulder_privacy", 0).edit().clear().apply()
                            policyAcknowledged = false
                            privacyAccepted = false
                            profile = null
                            onboarding = 0
                            screen = Screen.PERSONAL
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PrivacyGate(policyText: String, consentText: String, policyAlreadyAcknowledged: Boolean, onAcknowledgePolicy: () -> Unit, onGiveConsent: () -> Unit) {
    var readPolicy by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    var consentStep by remember(policyAlreadyAcknowledged) { mutableStateOf(policyAlreadyAcknowledged) }
    val uriHandler = LocalUriHandler.current
    val content = if (consentStep) consentText else policyText
    Column(Modifier.fillMaxSize().background(Background).padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(if (consentStep) "Согласие на обработку данных" else "Политика конфиденциальности", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(if (consentStep) "Это отдельное согласие. Вы можете отказаться и закрыть приложение." else "Для работы приложения ознакомьтесь с политикой.", Modifier.padding(top = 8.dp, bottom = 12.dp), color = Secondary, fontSize = 14.sp)
        Card(Modifier.weight(1f).fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Text(content, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), color = Ink, fontSize = 13.sp, lineHeight = 19.sp)
        }
        TextButton(onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Открыть веб-версию политики")
        }
        if (!consentStep) {
            Row(Modifier.fillMaxWidth().clickable { readPolicy = !readPolicy }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = readPolicy, onCheckedChange = { readPolicy = it })
                Text("Я ознакомился(лась) с политикой", fontSize = 13.sp)
            }
            Button(onClick = { onAcknowledgePolicy(); consentStep = true }, enabled = readPolicy, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(17.dp), colors = ButtonDefaults.buttonColors(containerColor = Brand)) { Text("Далее") }
        } else {
            Row(Modifier.fillMaxWidth().clickable { consent = !consent }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = consent, onCheckedChange = { consent = it })
                Text("Отдельно даю согласие на обработку данных для работы Schedule", fontSize = 13.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { consentStep = false }, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(17.dp)) { Text("Назад") }
                Button(onClick = onGiveConsent, enabled = consent, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(17.dp), colors = ButtonDefaults.buttonColors(containerColor = Brand)) { Text("Даю согласие") }
            }
        }
    }
}

@Composable
private fun OnboardingScreen(
    step: Int, role: String, selectedName: String, choices: List<String>,
    choicesLoading: Boolean, choicesError: String?, onRetryChoices: () -> Unit,
    onRole: (String) -> Unit, onName: (String) -> Unit, onContinue: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var choiceQuery by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(Background).padding(horizontal = 22.dp, vertical = 18.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(if (step == 0 || step == 1 || step == 2) 68.dp else 0.dp))
            Image(painterResource(R.drawable.shoulder_logo), contentDescription = "Schedule", modifier = Modifier.size(76.dp), contentScale = ContentScale.Fit)
            Text("Schedule", color = Brand, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(22.dp))
            when (step) {
                0 -> {
                    Text("Добро пожаловать\nв Schedule", Modifier.fillMaxWidth(), fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text("Расписание «ОБПОУ КГПК»\nтеперь на Android", color = Secondary, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(30.dp))
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = Brand, modifier = Modifier.size(24.dp))
                            Column(Modifier.padding(start = 14.dp)) {
                                Text("Данные профиля хранятся на устройстве", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Spacer(Modifier.height(5.dp))
                                Text("Для загрузки расписания выбранное ФИО или группа передаются в запросе к серверу колледжа.", color = Secondary, fontSize = 12.sp, lineHeight = 16.sp)
                            }
                        }
                    }
                }
                1 -> {
                    Text("Что нового", Modifier.fillMaxWidth(), fontSize = 25.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            listOf(
                                Triple(Icons.Default.WifiOff, "Без интернета", "Последнее загруженное расписание доступно офлайн"),
                                Triple(Icons.Default.History, "История занятий", "Прошедшие недели хранятся на устройстве"),
                                Triple(Icons.Default.EventAvailable, "Пары в календаре", "КГПК создаёт отдельный календарь на устройстве"),
                                Triple(Icons.Default.Search, "Поиск", "Преподаватели, кабинеты и группы"),
                                Triple(Icons.Default.Groups, "Мои группы", "Преподаватели могут сохранить до трёх групп")
                            ).forEachIndexed { index, (icon, title, desc) ->
                                FeatureInfoRow(icon, title, desc)
                                if (index < 4) HorizontalDivider(color = Background)
                            }
                        }
                    }
                }
                else -> {
                    Text("Давайте начнём", Modifier.fillMaxWidth(), fontSize = 25.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text("Настройте своё расписание", color = Secondary, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(22.dp))
                    Text("Вы", Modifier.fillMaxWidth(), color = Secondary, fontSize = 12.sp)
                    Box {
                        OneUiSelectionField(role, "Выберите роль") { menu = true }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            listOf("Преподаватель", "Студент").forEach { item -> DropdownMenuItem(text = { Text(item) }, onClick = { onRole(item); choiceQuery = ""; menu = false }) }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(if (role == "Преподаватель") "Ваше ФИО" else "Ваша группа", Modifier.fillMaxWidth(), color = Secondary, fontSize = 12.sp)
                    Box {
                        OneUiSelectionField(
                            selectedName,
                            when {
                                choicesLoading -> "Загружаем список…"
                                choicesError != null -> "Список не загружен · нажмите для повтора"
                                choices.isEmpty() -> "Список пока пуст"
                                else -> "Поиск или выберите"
                            }
                        ) { picker = true }
                    }
                    if (choicesLoading || choicesError != null || choices.isEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                when {
                                    choicesLoading -> "Получаем список с сервера колледжа…"
                                    choicesError != null -> choicesError
                                    else -> "В списке пока нет вариантов."
                                },
                                Modifier.weight(1f), color = if (choicesError != null) Color(0xFFB3261E) else Secondary,
                                fontSize = 12.sp, lineHeight = 16.sp
                            )
                            if (!choicesLoading) TextButton(onClick = onRetryChoices) { Text("Повторить") }
                        }
                    }
                    if (picker) {
                        AlertDialog(
                            onDismissRequest = { picker = false },
                            title = { Text(if (role == "Преподаватель") "Выберите преподавателя" else "Выберите группу") },
                            text = {
                                Column {
                                    OutlinedTextField(
                                        choiceQuery, { choiceQuery = it }, Modifier.fillMaxWidth(),
                                        leadingIcon = { Icon(Icons.Default.Search, null, tint = Brand) },
                                        placeholder = { Text("Поиск") }, singleLine = true,
                                        shape = RoundedCornerShape(18.dp)
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    when {
                                        choicesLoading -> Box(Modifier.fillMaxWidth().height(100.dp), Alignment.Center) { CircularProgressIndicator(color = Brand) }
                                        choicesError != null -> Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(choicesError, color = Color(0xFFB3261E), fontSize = 13.sp)
                                            TextButton(onClick = onRetryChoices) { Text("Повторить загрузку") }
                                        }
                                        choices.isEmpty() -> Text("Список пуст", Modifier.padding(12.dp), color = Secondary)
                                        else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                            val filtered = choices.filter { it.contains(choiceQuery, true) }.take(100)
                                            if (filtered.isEmpty()) item { Text("Ничего не найдено", Modifier.padding(12.dp), color = Secondary) }
                                            items(filtered) { item ->
                                                Text(item, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onName(item); picker = false }.padding(14.dp), color = Ink)
                                                HorizontalDivider(color = Background)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = { TextButton(onClick = { picker = false }) { Text("Закрыть") } }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Профиль и список групп сохраняются на устройстве.", color = Secondary, fontSize = 12.sp)
                }
            }
        }
        Button(onClick = onContinue, enabled = step < 2 || selectedName.isNotBlank(), modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = Brand)) {
            Text(if (step < 2) "Продолжить" else "Начать", fontSize = 17.sp)
        }
    }
}

@Composable
private fun FeatureInfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, description: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xFFEAF1FF)), Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Brand, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(description, color = Secondary, fontSize = 11.sp, lineHeight = 14.sp)
        }
    }
}

@Composable
private fun OneUiSelectionField(value: String, placeholder: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(value.ifBlank { placeholder }, Modifier.weight(1f), color = if (value.isBlank()) Secondary else Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Default.ExpandMore, null, tint = Secondary)
    }
}

@Composable
private fun SplashScreen() {
    Column(Modifier.fillMaxSize().background(Color(0xFF2456C8)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Image(painterResource(R.drawable.shoulder_logo), contentDescription = "Schedule", modifier = Modifier.size(132.dp), contentScale = ContentScale.Fit)
        Spacer(Modifier.height(14.dp))
        Text("Schedule", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text("ОБПОУ КГПК", color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
    }
}

@Composable
private fun OneUiHeader(
    title: String,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Box(Modifier.fillMaxWidth().height(68.dp)) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        leading?.let { Box(Modifier.align(Alignment.CenterStart)) { it() } }
        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

@Composable
private fun BottomBar(screen: Screen, showGroups: Boolean, onSelect: (Screen) -> Unit, onSearch: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        BottomItem("Личное", Icons.Default.CalendarMonth, screen == Screen.PERSONAL, Modifier.weight(1f)) { onSelect(Screen.PERSONAL) }
        if (showGroups) BottomItem("Мои группы", Icons.Default.Groups, screen in listOf(Screen.GROUPS, Screen.GROUP_EDIT), Modifier.weight(1f)) { onSelect(Screen.GROUPS) }
        BottomItem("Поиск", Icons.Default.Search, screen in listOf(Screen.SEARCH, Screen.SEARCH_SCHEDULE), Modifier.weight(1f), onSearch)
    }
}

@Composable
private fun BottomItem(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.height(58.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(18.dp)).background(if (selected) Color(0xFFEAF1FF) else Color.Transparent), Alignment.Center) {
            Icon(icon, null, tint = if (selected) Brand else Secondary, modifier = Modifier.size(21.dp))
        }
        Text(title, color = if (selected) Brand else Secondary, fontSize = 10.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
private fun ScheduleScreen(title: String, subtitle: String, profile: UserProfileEntity?, group: String?, target: ScheduleTarget? = null, onBack: (() -> Unit)? = null, onHistory: (() -> Unit)? = null, onSettings: () -> Unit, onCalendarSync: (List<LessonDto>, String) -> Unit, syncToCalendar: Boolean = false) {
    val repo = LocalRepository.current
    val context = LocalContext.current
    val scheduleOwner = when {
        target != null -> repo.ownerKey(target)
        profile != null -> repo.ownerKey(profile, group)
        else -> ""
    }
    var lessons by remember(group, profile, target) { mutableStateOf<List<LessonDto>>(emptyList()) }
    var loading by remember(group, profile, target) { mutableStateOf(true) }
    var error by remember(group, profile, target) { mutableStateOf<String?>(null) }
    var selectedDate by remember(group, profile, target) { mutableStateOf("") }
    var reload by remember(group, profile, target) { mutableIntStateOf(0) }
    LaunchedEffect(group, profile, target, reload) {
        loading = true; error = null
        if (profile != null) runCatching { if (target != null) repo.searchLessons(target) else repo.lessons(profile, group) }
                .onSuccess {
                    val visibleLessons = it.filterNot { lesson -> lesson.isEmpty }
                    lessons = visibleLessons
                    val dates = visibleLessons.mapNotNull { lesson -> runCatching { LocalDate.parse(lesson.date.take(10)) }.getOrNull() }
                    selectedDate = LocalDate.now().toString().takeIf { today -> dates.any { it.toString() == today } }
                        ?: visibleLessons.firstOrNull()?.date?.take(10).orEmpty()
                    if (syncToCalendar && visibleLessons.isNotEmpty() && CalendarSync.hasPermission(context)) onCalendarSync(visibleLessons, scheduleOwner)
                }
            .onFailure { error = if (repo.offlineMode) "В базе пока нет сохранённой недели расписания." else "Не удалось загрузить расписание. Проверьте подключение и попробуйте ещё раз." }
        loading = false
    }
    val weekStart = lessons.mapNotNull { runCatching { LocalDate.parse(it.date.take(10)) }.getOrNull() }
        .minOrNull()?.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
    val weekDates = weekStart?.let { monday -> (0..6).map { monday.plusDays(it.toLong()).toString() } }.orEmpty()
    val selectedLessons = lessons.filter { it.date.take(10) == selectedDate }
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = if (onHistory != null) 38.dp else 14.dp, bottom = 14.dp)) {
        OneUiHeader(
            title, subtitle,
            leading = when {
                onHistory != null -> ({ IconButton(onClick = onHistory) { Icon(Icons.Default.History, "История") } })
                onBack != null -> ({ IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } })
                else -> null
            },
            trailing = {
                IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Настройки") }
            }
        )
        if (repo.offlineMode) OfflineBadge()
        Spacer(Modifier.height(18.dp))
        when {
            loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Brand) }
            error != null -> EmptyPanel(error!!, "Повторить") { reload++ }
            lessons.isEmpty() -> EmptyPanel("Занятий в ответе сервера нет.", null, null)
            weekDates.isNotEmpty() -> {
                CalendarWeekStrip(weekDates, selectedDate, onSelect = { selectedDate = it })
                Spacer(Modifier.height(12.dp))
                if (selectedLessons.isEmpty()) {
                    EmptyPanel("На этот день занятий нет.", null, null)
                } else ScheduleCard(selectedDate, selectedLessons, Modifier.weight(1f)) { delta ->
                    val index = weekDates.indexOf(selectedDate).coerceAtLeast(0)
                    selectedDate = weekDates[(index + delta).coerceIn(0, weekDates.lastIndex)]
                }
            }
        }
    }
}

@Composable
private fun CalendarWeekStrip(dates: List<String>, selected: String, onSelect: (String) -> Unit) {
    val monthTitle = runCatching {
        LocalDate.parse(selected).format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale("ru"))).replaceFirstChar { it.uppercase() }
    }.getOrDefault("")
    Column {
        Text(monthTitle, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            dates.forEach { date ->
                val parsed = runCatching { LocalDate.parse(date) }.getOrNull() ?: return@forEach
                val active = date == selected
                Column(Modifier.clip(RoundedCornerShape(18.dp)).background(if (active) Brand else Color.Transparent).clickable { onSelect(date) }.padding(horizontal = 10.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(parsed.format(DateTimeFormatter.ofPattern("EE", Locale("ru"))).replaceFirstChar { it.uppercase() }, color = if (active) Color.White else Secondary, fontSize = 10.sp)
                    Text(parsed.dayOfMonth.toString(), color = if (active) Color.White else Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ScheduleCard(date: String, lessons: List<LessonDto>, modifier: Modifier = Modifier, onSwipe: (Int) -> Unit) {
    val parsed = runCatching { LocalDate.parse(date) }.getOrNull()
    val header = parsed?.format(DateTimeFormatter.ofPattern("EEEE · d MMMM", Locale("ru")))?.replaceFirstChar { it.uppercase() } ?: date
    Card(modifier.fillMaxWidth().pointerInput(date) {
        var drag = 0f
        detectHorizontalDragGestures(onHorizontalDrag = { _, amount -> drag += amount }, onDragEnd = { if (drag < -60) onSwipe(1) else if (drag > 60) onSwipe(-1); drag = 0f })
    }, shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text(header, Modifier.padding(bottom = 10.dp), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            HorizontalDivider(color = Background)
            LazyColumn {
                items(lessons.sortedBy { it.number }, key = { it.id }) { lesson -> LessonRow(lesson) }
            }
        }
    }
}

@Composable
private fun LessonRow(lesson: LessonDto) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFFE9F1FF)), Alignment.Center) { Text(lesson.number.toString(), color = Brand, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Text(lesson.discipline?.takeUnless { it.equals("None", true) } ?: "—", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            CalendarSync.timeLabel(lesson.number)?.let { Text(it, color = Brand, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
            val secondary = (lesson.teachers + listOfNotNull(lesson.groupName?.takeUnless { it.equals("None", true) })).distinct().joinToString(" · ")
            if (secondary.isNotBlank()) Text(secondary, color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val location = lesson.classrooms.firstOrNull() ?: lesson.building?.let { "$it корп." } ?: "—"
        Text(location, Modifier.clip(RoundedCornerShape(13.dp)).background(Color(0xFFEAF3FF)).padding(horizontal = 10.dp, vertical = 7.dp), color = Brand, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
    HorizontalDivider(color = Background)
}

@Composable
private fun GroupScheduleScreen(profile: UserProfileEntity?, groups: List<String>, active: String, onSelect: (String) -> Unit, onEdit: () -> Unit, onSettings: () -> Unit, onCalendarSync: (List<LessonDto>, String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(vertical = 14.dp)) {
        OneUiHeader("Мои группы", profile?.selectedName, leading = {
            Spacer(Modifier.size(48.dp))
        }, trailing = {
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Изменить группы") }
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Настройки") }
        })
        if (groups.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEach { name -> FilterChip(selected = active == name, onClick = { onSelect(name) }, label = { Text(name) }) }
            }
        }
        if (active.isBlank()) EmptyPanel("Добавьте группу, чтобы видеть её расписание.", "Добавить группу") { onEdit() }
        else ScheduleScreen("Расписание группы", active, profile, active, onSettings = onSettings, onCalendarSync = onCalendarSync)
    }
}

@Composable
private fun GroupEditorScreen(profile: UserProfileEntity?, groups: List<String>, choices: List<String>, onAdd: (String) -> Unit, onRemove: (String) -> Unit, onSave: () -> Unit, onCancel: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp)) {
        OneUiHeader("Мои группы", profile?.selectedName, leading = { IconButton(onClick = onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } }, trailing = { Spacer(Modifier.size(48.dp)) })
        Spacer(Modifier.height(16.dp))
        Card(Modifier.weight(1f).fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            LazyColumn(Modifier.padding(horizontal = 16.dp)) {
                items(groups) { name -> Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { Text(name, Modifier.weight(1f), fontWeight = FontWeight.Medium); IconButton(onClick = { onRemove(name) }) { Icon(Icons.Default.RemoveCircle, "Удалить", tint = Color(0xFFE64545)) } }; HorizontalDivider(color = Background) }
                item { TextButton(onClick = { adding = true }, enabled = groups.size < 3, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.AddCircle, null, tint = Color(0xFF34A853)); Text("Добавить группу", Modifier.padding(start = 8.dp)) } }
            }
        }
        Text("Максимум: 3", Modifier.padding(vertical = 8.dp), color = Secondary)
        Button(onClick = onSave, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(17.dp), colors = ButtonDefaults.buttonColors(containerColor = Brand)) { Text("Сохранить") }
        if (adding) {
            var filter by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { adding = false }, title = { Text("Добавить группу") }, text = {
                Column {
                    OutlinedTextField(filter, { filter = it }, label = { Text("Поиск") }, singleLine = true)
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(choices.filter { it !in groups && it.contains(filter, true) }.take(80)) { name -> Text(name, Modifier.fillMaxWidth().clickable { onAdd(name); adding = false }.padding(12.dp)) }
                    }
                }
            }, confirmButton = { TextButton(onClick = { adding = false }) { Text("Готово") } })
        }
    }
}

@Composable
private fun SearchScreen(category: Category, query: String, building: Int, results: List<String>, offlineMode: Boolean, onCategory: (Category) -> Unit, onQuery: (String) -> Unit, onBuilding: (Int) -> Unit, onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp)) {
        OneUiHeader("Поиск", "Преподаватели, кабинеты и группы")
        if (offlineMode) OfflineBadge()
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(query, onQuery, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Поиск") }, leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(18.dp))
        CategoryTabs(category, onCategory)
        if (category == Category.ROOMS) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { (1..4).forEach { FilterChip(building == it, { onBuilding(it) }, label = { Text("$it корпус", fontSize = 11.sp) }) } }
        }
        Spacer(Modifier.height(8.dp))
        Card(Modifier.weight(1f).fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            val filtered = results.filter { it.contains(query, ignoreCase = true) }
            if (filtered.isEmpty()) Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                Text(when { results.isNotEmpty() -> "Ничего не найдено"; offlineMode -> "Этот список ещё не сохранён в базе данных."; else -> "Загрузка или ошибка соединения" }, color = Secondary)
            }
            else LazyColumn(Modifier.padding(horizontal = 16.dp)) {
                items(filtered, key = { it }) { item ->
                    val icon = when (category) { Category.TEACHERS -> Icons.Default.Person; Category.ROOMS -> Icons.Default.MeetingRoom; Category.GROUPS -> Icons.Default.Groups }
                    Row(Modifier.fillMaxWidth().clickable { onSelect(item) }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xFFEAF1FF)), Alignment.Center) { Icon(icon, null, tint = Brand, modifier = Modifier.size(20.dp)) }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(item, fontWeight = FontWeight.Medium, color = Ink, fontSize = 14.sp)
                            if (category == Category.ROOMS) Text("$building корпус", color = Secondary, fontSize = 11.sp)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = Secondary)
                    }
                    HorizontalDivider(color = Background)
                }
            }
        }
    }
}

@Composable
private fun HistoryScreen(profile: UserProfileEntity?, repo: ru.kgcollege.shoulder.data.ScheduleRepository, onBack: () -> Unit) {
    val ownerKey = profile?.let { repo.ownerKey(it) }.orEmpty()
    val weeks by repo.history(ownerKey).collectAsState(initial = emptyList())
    var selected by remember { mutableStateOf<HistoryWeekEntity?>(null) }
    val selectedLessons = selected?.let { repo.historyLessons(it) }.orEmpty()
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        OneUiHeader("История занятий", profile?.selectedName, leading = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } }, trailing = { Spacer(Modifier.size(48.dp)) })
        Spacer(Modifier.height(18.dp))
        Card(Modifier.fillMaxSize(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            if (weeks.isEmpty()) Box(Modifier.fillMaxSize().padding(20.dp), Alignment.Center) {
                Text("Здесь появятся недели после завершения занятий. История хранится на устройстве до одного года.", color = Secondary)
            } else LazyColumn(Modifier.padding(horizontal = 16.dp)) {
                items(weeks, key = { it.weekStart }) { week ->
                    val dates = runCatching {
                        val start = LocalDate.parse(week.weekStart)
                        val weekLessons = repo.historyLessons(week)
                        val end = weekLessons.mapNotNull { runCatching { LocalDate.parse(it.date.take(10)) }.getOrNull() }.maxOrNull() ?: start.plusDays(4)
                        "${start.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))} – ${end.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))}"
                    }.getOrDefault(week.weekStart)
                    Row(Modifier.fillMaxWidth().clickable { selected = week }.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CalendarMonth, null, tint = Brand)
                        Text(dates, Modifier.weight(1f).padding(start = 12.dp), fontWeight = FontWeight.Medium)
                        Icon(Icons.Default.ChevronRight, null, tint = Secondary)
                    }
                    HorizontalDivider(color = Background)
                }
            }
        }
        Text("История хранится на устройстве до одного года.", Modifier.padding(top = 10.dp), color = Secondary, fontSize = 12.sp)
    }
    selected?.let { week ->
        val start = runCatching { LocalDate.parse(week.weekStart) }.getOrNull()
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(start?.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru"))) ?: "Расписание") },
            text = {
                if (selectedLessons.isEmpty()) Text("В этой неделе нет сохранённых занятий.")
                else LazyColumn(Modifier.heightIn(max = 420.dp)) { items(selectedLessons.sortedWith(compareBy<LessonDto> { it.date }.thenBy { it.number }), key = { it.id }) { LessonRow(it) } }
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Закрыть") } }
        )
    }
}

@Composable
private fun SettingsScreen(profile: UserProfileEntity?, calendarAllowed: Boolean, onCalendarPermission: () -> Unit, offlineMode: Boolean, onOfflineMode: (Boolean) -> Unit, onBack: () -> Unit, onReset: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var showPolicy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val policyText = remember { context.assets.open("privacy_policy.txt").bufferedReader().use { it.readText() } }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        OneUiHeader("Настройки", leading = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } }, trailing = { Spacer(Modifier.size(48.dp)) })
        Spacer(Modifier.height(18.dp))
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(18.dp)) {
                Text("Профиль", color = Secondary, fontSize = 13.sp)
                Text(profile?.selectedName.orEmpty(), Modifier.padding(top = 5.dp), fontWeight = FontWeight.SemiBold)
                Text(profile?.role.orEmpty(), color = Secondary, fontSize = 14.sp)
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = Background)
                Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Storage, null, tint = Brand); Text("Данные профиля и групп хранятся на устройстве.", Modifier.padding(start = 12.dp), fontSize = 14.sp) }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (BuildConfig.DEBUG) Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (offlineMode) Icons.Default.WifiOff else Icons.Default.Wifi, null, tint = Brand)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                    Text("Без интернета (debug)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("Проверять кэш и историю из БД", color = Secondary, fontSize = 12.sp)
                }
                Switch(checked = offlineMode, onCheckedChange = onOfflineMode)
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth().clickable { showPolicy = true }, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Policy, null, tint = Brand); Text("Политика конфиденциальности", Modifier.padding(start = 12.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Открыть политику на сайте")
        }
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth().clickable { confirm = true }, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.ManageAccounts, null, tint = Color(0xFFE64545)); Text("Отозвать согласие и удалить данные", Modifier.padding(start = 12.dp), color = Color(0xFFE64545)) }
        }
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth().clickable(onClick = onCalendarPermission), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Event, null, tint = Brand)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Доступ к календарю", fontWeight = FontWeight.Medium)
                    Text(if (calendarAllowed) "Разрешён" else "Нажмите, чтобы запросить доступ", color = Secondary, fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text("Shoulder · Версия 1.0", Modifier.align(Alignment.CenterHorizontally), color = Secondary, fontSize = 13.sp)
        if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Отозвать согласие?") }, text = { Text("Профиль, группы, кэш и история будут удалены. При наличии разрешения приложение удалит свой календарь и события. Затем функции будут заблокированы до нового согласия.") }, confirmButton = { TextButton(onClick = onReset) { Text("Удалить и продолжить") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } })
        if (showPolicy) AlertDialog(onDismissRequest = { showPolicy = false }, title = { Text("Политика конфиденциальности") }, text = { Text(policyText, Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), fontSize = 12.sp, lineHeight = 17.sp) }, confirmButton = { TextButton(onClick = { showPolicy = false }) { Text("Закрыть") } })
    }
}

@Composable
private fun EmptyPanel(message: String, action: String?, onAction: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(message, color = Secondary)
        if (action != null && onAction != null) { Spacer(Modifier.height(14.dp)); Button(onAction, colors = ButtonDefaults.buttonColors(containerColor = Brand)) { Text(action) } }
    }
}
