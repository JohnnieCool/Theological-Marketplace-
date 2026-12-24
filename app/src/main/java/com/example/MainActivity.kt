package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ui.screens.*
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodels.AiDevotionalViewModel
import com.example.ui.viewmodels.MinistryViewModel
import com.example.ui.viewmodels.ShopViewModel
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

private const val APP_CHECK_TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(APP_CHECK_TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(APP_CHECK_TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
        } else {
            val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                }
            }
        }
    } catch (e: Exception) {
        Log.e(APP_CHECK_TAG, "Failed to initialize Firebase App Check", e)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        val uid = user.uid
        key(uid) {
            AuthenticatedMinistryShell(
                currentUserId = uid,
                onSignedOut = { currentUser = null }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthenticatedMinistryShell(
    currentUserId: String,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val ministryViewModel: MinistryViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer { MinistryViewModel(context.applicationContext, currentUserId) }
        }
    )
    val aiViewModel: AiDevotionalViewModel = viewModel(
        key = "ai_$currentUserId",
        factory = viewModelFactory {
            initializer { AiDevotionalViewModel(context.applicationContext) }
        }
    )
    val shopViewModel: ShopViewModel = viewModel(
        key = "shop_$currentUserId",
        factory = viewModelFactory {
            initializer { ShopViewModel(context.applicationContext, currentUserId) }
        }
    )

    var currentTab by remember { mutableIntStateOf(0) }
    var isAdminMode by remember { mutableStateOf(false) }
    var showSermonsSubTab by remember { mutableStateOf(false) }
    var openCartOnShop by remember { mutableStateOf(false) }
    var showAuthDialog by remember { mutableStateOf(false) }

    val actionMessage by ministryViewModel.actionMessage.collectAsStateWithLifecycle()
    val shopMessage by shopViewModel.actionMessage.collectAsStateWithLifecycle()
    val cartCount by shopViewModel.cartTotalCount.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(actionMessage) {
        val msg = actionMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            ministryViewModel.clearMessage()
        }
    }

    LaunchedEffect(shopMessage) {
        val msg = shopMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            shopViewModel.clearMessage()
        }
    }

    if (currentTab != 0) {
        BackHandler { currentTab = 0 }
    }

    val tabTitles = listOf(
        "Ministry Pulse",
        "Events & Dashboard",
        "Prayer Wall",
        "AI Study Guide",
        if (showSermonsSubTab) "Sermons & Give" else "Ministry Shop"
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text(tabTitles[currentTab]) },
                    actions = {
                        IconButton(
                            onClick = {
                                showSermonsSubTab = false
                                currentTab = 4
                                if (cartCount > 0) openCartOnShop = true
                            },
                            modifier = Modifier.testTag("topbar_shop_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (cartCount > 0) {
                                        Badge { Text(cartCount.toString()) }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ShoppingBag,
                                    contentDescription = "Ministry Shop Bag"
                                )
                            }
                        }
                        IconButton(
                            onClick = { showAuthDialog = true },
                            modifier = Modifier.testTag("profile_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = "Congregation Profile"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        titleContentColor = MaterialTheme.colorScheme.onPrimary,
                        actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary
                    ) {
                        NavigationBarItem(
                            selected = currentTab == 0,
                            onClick = { currentTab = 0 },
                            icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                            label = { Text("Pulse") },
                            modifier = Modifier.testTag("nav_home")
                        )
                        NavigationBarItem(
                            selected = currentTab == 1,
                            onClick = { currentTab = 1 },
                            icon = { Icon(Icons.Default.Event, contentDescription = "Events") },
                            label = { Text("Events") },
                            modifier = Modifier.testTag("nav_events")
                        )
                        NavigationBarItem(
                            selected = currentTab == 2,
                            onClick = { currentTab = 2 },
                            icon = { Icon(Icons.Default.Favorite, contentDescription = "Prayers") },
                            label = { Text("Prayers") },
                            modifier = Modifier.testTag("nav_prayers")
                        )
                        NavigationBarItem(
                            selected = currentTab == 3,
                            onClick = { currentTab = 3 },
                            icon = { Icon(Icons.Default.AutoAwesome, contentDescription = "AI Word") },
                            label = { Text("AI Word") },
                            modifier = Modifier.testTag("nav_ai")
                        )
                        NavigationBarItem(
                            selected = currentTab == 4,
                            onClick = { currentTab = 4 },
                            icon = { Icon(Icons.Default.Storefront, contentDescription = "Ministry Shop") },
                            label = { Text("Shop") },
                            modifier = Modifier.testTag("nav_shop")
                        )
                    }
                }
            }
        ) { padding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NavigationRailItem(
                            selected = currentTab == 0,
                            onClick = { currentTab = 0 },
                            icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                            label = { Text("Pulse") }
                        )
                        NavigationRailItem(
                            selected = currentTab == 1,
                            onClick = { currentTab = 1 },
                            icon = { Icon(Icons.Default.Event, contentDescription = "Events") },
                            label = { Text("Events") }
                        )
                        NavigationRailItem(
                            selected = currentTab == 2,
                            onClick = { currentTab = 2 },
                            icon = { Icon(Icons.Default.Favorite, contentDescription = "Prayers") },
                            label = { Text("Prayers") }
                        )
                        NavigationRailItem(
                            selected = currentTab == 3,
                            onClick = { currentTab = 3 },
                            icon = { Icon(Icons.Default.AutoAwesome, contentDescription = "AI Word") },
                            label = { Text("AI Word") }
                        )
                        NavigationRailItem(
                            selected = currentTab == 4,
                            onClick = { currentTab = 4 },
                            icon = { Icon(Icons.Default.Storefront, contentDescription = "Ministry Shop") },
                            label = { Text("Shop") }
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        0 -> HomeScreen(
                            viewModel = ministryViewModel,
                            onNavigateToEvents = { openAdmin ->
                                isAdminMode = openAdmin
                                currentTab = 1
                            },
                            onNavigateToPrayers = { currentTab = 2 },
                            onNavigateToDevotional = { currentTab = 3 },
                            onNavigateToShop = {
                                showSermonsSubTab = false
                                currentTab = 4
                            },
                            onNavigateToSermons = {
                                showSermonsSubTab = true
                                currentTab = 4
                            }
                        )
                        1 -> EventsScreen(
                            viewModel = ministryViewModel,
                            isAdminMode = isAdminMode,
                            onSetAdminMode = { isAdminMode = it }
                        )
                        2 -> PrayerScreen(
                            viewModel = ministryViewModel,
                            currentUserId = currentUserId
                        )
                        3 -> DevotionalScreen(viewModel = aiViewModel)
                        4 -> Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = !showSermonsSubTab,
                                    onClick = { showSermonsSubTab = false },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hub_shop_chip"),
                                    label = { Text("Ministry Shop") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Storefront, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                )
                                FilterChip(
                                    selected = showSermonsSubTab,
                                    onClick = { showSermonsSubTab = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hub_sermons_chip"),
                                    label = { Text("Sermons & Give") },
                                    leadingIcon = {
                                        Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                if (showSermonsSubTab) {
                                    SermonsScreen()
                                } else {
                                    ShopScreen(
                                        viewModel = shopViewModel,
                                        showCartDialogExternal = openCartOnShop,
                                        onDismissCartDialogExternal = { openCartOnShop = false }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAuthDialog) {
        AuthDialog(
            onDismiss = { showAuthDialog = false },
            onSignedOut = onSignedOut
        )
    }
}
