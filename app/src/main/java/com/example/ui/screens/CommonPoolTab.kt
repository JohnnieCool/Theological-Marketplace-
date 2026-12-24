package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.PoolContribution
import com.example.data.PoolRepository
import com.example.data.PoolRequest
import com.example.data.PoolSummary
import com.example.data.ShopRepository
import com.example.ui.viewmodels.ShopViewModel
import com.example.ui.viewmodels.UiState
import java.util.Locale

@Composable
fun CommonPoolTab(viewModel: ShopViewModel) {
    val context = LocalContext.current
    val websiteUrl = stringResource(id = R.string.website_url)
    val requestsState by viewModel.poolRequestsState.collectAsStateWithLifecycle()
    val contributionsState by viewModel.poolContributionsState.collectAsStateWithLifecycle()
    val summary by viewModel.poolSummary.collectAsStateWithLifecycle()

    var showAskDialog by remember { mutableStateOf(false) }
    var contributingTarget by remember { mutableStateOf<PoolRequest?>(null) }
    var showContributeDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            PoolSummaryCard(
                summary = summary,
                onAskFromPool = { showAskDialog = true },
                onGiveToPool = {
                    contributingTarget = null
                    showContributeDialog = true
                }
            )
        }

        when (val state = requestsState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
            is UiState.Error -> {
                item {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                }
            }
            is UiState.Success -> {
                if (state.data.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.VolunteerActivism,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp),
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Text("Community Assistance Pool", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Bear one another's burdens (Galatians 6:2). Members in need can request help from the common pool, and shop proceeds or member pledges support each request.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    item {
                        Text(
                            text = "Member Needs & Pool Requests",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    items(state.data, key = { it.id }) { req ->
                        PoolRequestCard(
                            request = req,
                            canMarkDisbursed = req.userId == viewModel.currentUserId || viewModel.isAdminUser,
                            onSupport = {
                                contributingTarget = req
                                showContributeDialog = true
                            },
                            onOpenGateway = { url ->
                                launchExternalGateway(context, url, websiteUrl)
                            },
                            onMarkDisbursed = { viewModel.markPoolRequestDisbursed(req.id) }
                        )
                    }
                }
            }
            else -> {}
        }

        val contributions = (contributionsState as? UiState.Success)?.data.orEmpty()
        if (contributions.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Pool & Shop-Share Ledger",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(contributions.take(8), key = { it.id }) { contrib ->
                PoolContributionRow(contrib)
            }
        }
    }

    if (showAskDialog) {
        AskPoolDialog(
            defaultGatewayUrl = websiteUrl,
            onDismiss = { showAskDialog = false },
            onSubmit = { name, title, desc, cat, cents, link ->
                viewModel.createPoolRequest(name, title, desc, cat, cents, link)
                showAskDialog = false
            }
        )
    }

    if (showContributeDialog) {
        ContributePoolDialog(
            targetRequest = contributingTarget,
            defaultGatewayUrl = websiteUrl,
            onDismiss = { showContributeDialog = false },
            onOpenGateway = { url -> launchExternalGateway(context, url, websiteUrl) },
            onRecordContribution = { name, cents, note ->
                viewModel.contributeToPool(name, contributingTarget, cents, note)
                showContributeDialog = false
            }
        )
    }
}

@Composable
private fun PoolSummaryCard(
    summary: PoolSummary,
    onAskFromPool: () -> Unit,
    onGiveToPool: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, tint = MaterialTheme.colorScheme.secondaryContainer)
                Text(
                    text = "COMMON ASSISTANCE POOL",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.secondaryContainer
                )
            }
            Text(
                text = formatCentsUsd(summary.availablePoolCents),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                text = "Total Pledged: ${formatCentsUsd(summary.totalPooledCents)} • Disbursed: ${formatCentsUsd(summary.totalDisbursedCents)} • ${summary.openRequestsCount} open request(s)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onGiveToPool,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pool_contribute_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    Icon(Icons.Default.VolunteerActivism, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Give to Pool")
                }
                OutlinedButton(
                    onClick = onAskFromPool,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pool_ask_button"),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.65f))
                ) {
                    Icon(Icons.Default.Handshake, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ask in Need")
                }
            }
        }
    }
}

@Composable
private fun PoolRequestCard(
    request: PoolRequest,
    canMarkDisbursed: Boolean,
    onSupport: () -> Unit,
    onOpenGateway: (String) -> Unit,
    onMarkDisbursed: () -> Unit
) {
    val progress = (request.fundedCents.toFloat() / request.requestedCents.coerceAtLeast(1)).coerceIn(0f, 1f)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = request.category,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Surface(
                    color = when (request.status) {
                        "DISBURSED" -> MaterialTheme.colorScheme.tertiaryContainer
                        "FUNDED" -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = request.status,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            Text(request.title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Requested by ${request.requesterName}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = request.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${formatCentsUsd(request.fundedCents)} received", style = MaterialTheme.typography.labelMedium)
                Text("Goal: ${formatCentsUsd(request.requestedCents)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = MaterialTheme.colorScheme.secondary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (request.status != "DISBURSED") {
                    Button(
                        onClick = onSupport,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("support_pool_${request.id}")
                    ) {
                        Text("Support Need")
                    }
                }
                if (request.paymentLink.isNotBlank()) {
                    OutlinedButton(
                        onClick = { onOpenGateway(request.paymentLink) },
                        modifier = Modifier.testTag("gateway_pool_${request.id}")
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = "Open Payment Gateway", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Gateway")
                    }
                }
                if (canMarkDisbursed && request.status != "DISBURSED") {
                    OutlinedButton(onClick = onMarkDisbursed) {
                        Text("Received")
                    }
                }
            }
        }
    }
}

@Composable
private fun PoolContributionRow(contrib: PoolContribution) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${contrib.contributorName} -> ${contrib.targetTitle}",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = contrib.gatewayNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "+${formatCentsUsd(contrib.amountCents)}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}

@Composable
private fun AskPoolDialog(
    defaultGatewayUrl: String,
    onDismiss: () -> Unit,
    onSubmit: (String, String, String, String, Int, String) -> Unit
) {
    var requesterName by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Groceries") }
    var amountDollars by remember { mutableStateOf("50.00") }
    var paymentLink by remember { mutableStateOf(defaultGatewayUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Request from Common Pool") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = requesterName,
                    onValueChange = { requesterName = it },
                    label = { Text("Your Name") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Need Summary*") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Details*") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Category", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(PoolRepository.ALLOWED_CATEGORIES) { cat ->
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                    }
                }
                OutlinedTextField(
                    value = amountDollars,
                    onValueChange = { amountDollars = it },
                    label = { Text("Amount Needed (USD)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = paymentLink,
                    onValueChange = { paymentLink = it },
                    label = { Text("External HTTPS Payment Link (Optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank() && description.isNotBlank()) {
                        val cents = ((amountDollars.toDoubleOrNull() ?: 25.0) * 100).toInt().coerceIn(100, 5000000)
                        onSubmit(requesterName, title, description, category, cents, paymentLink)
                    }
                }
            ) {
                Text("Submit Need")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun ContributePoolDialog(
    targetRequest: PoolRequest?,
    defaultGatewayUrl: String,
    onDismiss: () -> Unit,
    onOpenGateway: (String) -> Unit,
    onRecordContribution: (String, Int, String) -> Unit
) {
    var contributorName by remember { mutableStateOf("") }
    var amountDollars by remember { mutableStateOf("25.00") }
    var note by remember { mutableStateOf("Completed via Ministry Payment Gateway") }
    val gatewayUrl = targetRequest?.paymentLink?.takeIf { it.isNotBlank() } ?: defaultGatewayUrl

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (targetRequest == null) "Give to Common Pool" else "Support ${targetRequest.requesterName}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Step 1: Open the secure external payment gateway to send your gift, then record your pledge below so the congregation sees the updated pool total.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { onOpenGateway(gatewayUrl) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open External Payment Gateway")
                }
                OutlinedTextField(
                    value = contributorName,
                    onValueChange = { contributorName = it },
                    label = { Text("Your Name") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountDollars,
                    onValueChange = { amountDollars = it },
                    label = { Text("Amount (USD)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Gateway Reference / Encouragement") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cents = ((amountDollars.toDoubleOrNull() ?: 25.0) * 100).toInt().coerceIn(100, 10000000)
                    onRecordContribution(contributorName, cents, note)
                }
            ) {
                Text("Record Contribution")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

fun launchExternalGateway(context: Context, rawUrl: String, fallbackUrl: String) {
    val safeUrl = ShopRepository.sanitizeHttpsUrl(rawUrl).ifBlank {
        ShopRepository.sanitizeHttpsUrl(fallbackUrl).ifBlank { "https://www.willoftheson.com" }
    }
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
}

fun formatCentsUsd(cents: Int): String {
    return String.format(Locale.US, "$%.2f", cents / 100.0)
}
