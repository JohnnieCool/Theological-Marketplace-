package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ShopItem
import com.example.data.ShopOrder
import com.example.data.ShopRepository
import com.example.ui.viewmodels.ShopViewModel
import com.example.ui.viewmodels.UiState

private enum class ShopSubTab {
    CATALOG,
    COMMON_POOL,
    MY_ORDERS,
    SELL_AND_MANAGE
}

@Composable
fun ShopScreen(
    viewModel: ShopViewModel,
    showCartDialogExternal: Boolean = false,
    onDismissCartDialogExternal: () -> Unit = {}
) {
    val context = LocalContext.current
    val shopUrl = stringResource(id = R.string.shop_url)

    val itemsState by viewModel.shopItemsState.collectAsStateWithLifecycle()
    val myOrdersState by viewModel.myOrdersState.collectAsStateWithLifecycle()
    val sellerOrdersState by viewModel.sellerOrdersState.collectAsStateWithLifecycle()
    val cart by viewModel.cart.collectAsStateWithLifecycle()
    val cartCount by viewModel.cartTotalCount.collectAsStateWithLifecycle()
    val cartTotalCents by viewModel.cartTotalCents.collectAsStateWithLifecycle()
    val cartPoolShareCents by viewModel.cartPoolShareCents.collectAsStateWithLifecycle()

    var activeSubTab by remember { mutableStateOf(ShopSubTab.CATALOG) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var showCartDialog by remember { mutableStateOf(false) }
    var showProductDialog by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<ShopItem?>(null) }

    LaunchedEffect(showCartDialogExternal) {
        if (showCartDialogExternal) {
            showCartDialog = true
        }
    }

    val categories = listOf("All") + ShopRepository.ALLOWED_CATEGORIES

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            when {
                activeSubTab == ShopSubTab.CATALOG && cartCount > 0 -> {
                    ExtendedFloatingActionButton(
                        onClick = { showCartDialog = true },
                        modifier = Modifier.testTag("open_bag_fab"),
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                        icon = { Icon(Icons.Default.ShoppingBag, contentDescription = "Open Ministry Bag") },
                        text = { Text("Bag ($cartCount) • ${formatCentsUsd(cartTotalCents)}") }
                    )
                }
                activeSubTab == ShopSubTab.CATALOG || activeSubTab == ShopSubTab.SELL_AND_MANAGE -> {
                    ExtendedFloatingActionButton(
                        onClick = {
                            editingProduct = null
                            showProductDialog = true
                        },
                        modifier = Modifier.testTag("add_shop_item_fab"),
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                        icon = { Icon(Icons.Default.Add, contentDescription = "List Dropship Product") },
                        text = { Text("List Product") }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Sub-navigation: Storefront / Common Pool / My Orders / Sell & Dropship
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 6.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = activeSubTab == ShopSubTab.CATALOG,
                        onClick = { activeSubTab = ShopSubTab.CATALOG },
                        modifier = Modifier.testTag("shop_tab_catalog"),
                        label = { Text("Storefront") },
                        leadingIcon = { Icon(Icons.Default.Storefront, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )
                }
                item {
                    FilterChip(
                        selected = activeSubTab == ShopSubTab.COMMON_POOL,
                        onClick = { activeSubTab = ShopSubTab.COMMON_POOL },
                        modifier = Modifier.testTag("shop_tab_pool"),
                        label = { Text("Common Pool") },
                        leadingIcon = { Icon(Icons.Default.VolunteerActivism, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )
                }
                item {
                    FilterChip(
                        selected = activeSubTab == ShopSubTab.MY_ORDERS,
                        onClick = { activeSubTab = ShopSubTab.MY_ORDERS },
                        modifier = Modifier.testTag("shop_tab_orders"),
                        label = { Text("My Orders") },
                        leadingIcon = { Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )
                }
                item {
                    FilterChip(
                        selected = activeSubTab == ShopSubTab.SELL_AND_MANAGE,
                        onClick = { activeSubTab = ShopSubTab.SELL_AND_MANAGE },
                        modifier = Modifier.testTag("shop_tab_sell"),
                        label = { Text("Sell & Dropship") },
                        leadingIcon = { Icon(Icons.Default.LocalShipping, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )
                }
            }

            when (activeSubTab) {
                ShopSubTab.COMMON_POOL -> CommonPoolTab(viewModel = viewModel)
                ShopSubTab.CATALOG, ShopSubTab.SELL_AND_MANAGE -> {
                    val isSellerView = activeSubTab == ShopSubTab.SELL_AND_MANAGE

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search products, sellers, or dropship suppliers...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("shop_search_input"),
                        shape = RoundedCornerShape(14.dp)
                    )

                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(categories) { category ->
                            FilterChip(
                                selected = selectedCategory == category,
                                onClick = { selectedCategory = category },
                                label = { Text(category) }
                            )
                        }
                    }

                    when (val state = itemsState) {
                        is UiState.Loading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        is UiState.Error -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(state.message, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        is UiState.Success -> {
                            val filteredItems = remember(state.data, searchQuery, selectedCategory, isSellerView) {
                                state.data.filter { item ->
                                    val matchesOwner = !isSellerView || viewModel.isAdminUser || item.userId == viewModel.currentUserId
                                    val matchesCat = selectedCategory == "All" || item.category == selectedCategory
                                    val q = searchQuery.trim()
                                    val matchesQuery = q.isEmpty() ||
                                        item.name.contains(q, ignoreCase = true) ||
                                        item.sellerName.contains(q, ignoreCase = true) ||
                                        item.supplierName.contains(q, ignoreCase = true)
                                    matchesOwner && matchesCat && matchesQuery
                                }
                            }

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                item {
                                    ShopBannerCard(
                                        isSellerView = isSellerView,
                                        onOpenWebStore = { launchExternalGateway(context, shopUrl, shopUrl) },
                                        onListProduct = {
                                            editingProduct = null
                                            showProductDialog = true
                                        },
                                        onOpenPool = { activeSubTab = ShopSubTab.COMMON_POOL }
                                    )
                                }

                                if (isSellerView) {
                                    val incomingOrders = (sellerOrdersState as? UiState.Success)?.data.orEmpty()
                                    if (incomingOrders.isNotEmpty()) {
                                        item {
                                            SellerOrdersPanel(
                                                orders = incomingOrders,
                                                onUpdateStatus = { orderId, status ->
                                                    viewModel.updateSellerOrderStatus(orderId, status)
                                                }
                                            )
                                        }
                                    }
                                }

                                if (filteredItems.isEmpty()) {
                                    item {
                                        EmptyShopCatalogCard(
                                            isSellerView = isSellerView,
                                            onAddProduct = {
                                                editingProduct = null
                                                showProductDialog = true
                                            },
                                            onLoadStarterCatalog = { viewModel.seedStarterCatalog() }
                                        )
                                    }
                                } else {
                                    items(filteredItems, key = { it.id }) { item ->
                                        val canManage = viewModel.isAdminUser || item.userId == viewModel.currentUserId
                                        ShopProductCard(
                                            item = item,
                                            canManage = isSellerView && canManage,
                                            onAddToBag = { viewModel.addToCart(item) },
                                            onOpenWebUrl = { url -> launchExternalGateway(context, url, shopUrl) },
                                            onEdit = {
                                                editingProduct = item
                                                showProductDialog = true
                                            },
                                            onDelete = { viewModel.deleteShopItem(item.id) }
                                        )
                                    }
                                }
                            }
                        }
                        else -> {}
                    }
                }
                ShopSubTab.MY_ORDERS -> {
                    when (val state = myOrdersState) {
                        is UiState.Loading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        is UiState.Error -> {
                            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                Text(state.message, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        is UiState.Success -> {
                            if (state.data.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(Icons.Default.ShoppingBag, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
                                        Text("No orders yet", style = MaterialTheme.typography.titleMedium)
                                        Text("Browse storefront products or dropship items to place an order.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Button(onClick = { activeSubTab = ShopSubTab.CATALOG }) { Text("Browse Shop") }
                                    }
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(state.data, key = { it.id }) { order ->
                                        MemberOrderCard(
                                            order = order,
                                            onOpenGateway = { launchExternalGateway(context, order.paymentGatewayUrl, shopUrl) },
                                            onCancel = { viewModel.cancelMyOrder(order.id) }
                                        )
                                    }
                                }
                            }
                        }
                        else -> {}
                    }
                }
            }
        }
    }

    if (showCartDialog) {
        CartCheckoutDialog(
            cart = cart,
            totalCents = cartTotalCents,
            poolShareCents = cartPoolShareCents,
            shopUrl = shopUrl,
            onDismiss = {
                showCartDialog = false
                onDismissCartDialogExternal()
            },
            onIncrement = { viewModel.addToCart(it) },
            onDecrement = { viewModel.decrementCartItem(it) },
            onRemove = { viewModel.removeFromCart(it) },
            onSubmitOrder = { customerName, method, address, gatewayUrl, notes ->
                viewModel.placeOrder(
                    customerName = customerName,
                    fulfillmentMethod = method,
                    shippingAddress = address,
                    paymentGatewayUrl = gatewayUrl,
                    notes = notes,
                    onSuccess = {
                        showCartDialog = false
                        onDismissCartDialogExternal()
                        activeSubTab = ShopSubTab.MY_ORDERS
                    }
                )
            },
            onOpenWebGateway = { url -> launchExternalGateway(context, url, shopUrl) }
        )
    }

    if (showProductDialog) {
        ShopItemEditorDialog(
            itemToEdit = editingProduct,
            defaultShopUrl = shopUrl,
            isAdminUser = viewModel.isAdminUser,
            onDismiss = { showProductDialog = false },
            onSave = { seller, name, desc, cat, fulfillment, supplier, shipping, cents, stock, poolShare, inStock, featured, url ->
                val target = editingProduct
                if (target == null) {
                    viewModel.addShopItem(seller, name, desc, cat, fulfillment, supplier, shipping, cents, stock, poolShare, featured, url)
                } else {
                    viewModel.updateShopItem(target.id, seller, name, desc, cat, fulfillment, supplier, shipping, cents, stock, poolShare, inStock, featured, url)
                }
                showProductDialog = false
            }
        )
    }
}

@Composable
private fun ShopBannerCard(
    isSellerView: Boolean,
    onOpenWebStore: () -> Unit,
    onListProduct: () -> Unit,
    onOpenPool: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (isSellerView) "MEMBER DROPSHIPPING & FULFILLMENT" else "COMMUNITY DROPSHIP & MINISTRY SHOP",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondaryContainer
            )
            Text(
                text = if (isSellerView) "List Dropship Products & Fulfill Orders" else "Shop, Dropship & Support the Common Pool",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                text = "Every member can list dropship or church-pickup products, launch external payment gateways, and pledge a share to help brothers and sisters in need.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onListProduct, modifier = Modifier.testTag("banner_list_product_button")) {
                    Icon(Icons.Default.AddBusiness, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("List Product")
                }
                OutlinedButton(
                    onClick = if (isSellerView) onOpenWebStore else onOpenPool,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.55f))
                ) {
                    Text(if (isSellerView) "Web Store" else "Common Pool")
                }
            }
        }
    }
}

@Composable
private fun ShopProductCard(
    item: ShopItem,
    canManage: Boolean,
    onAddToBag: () -> Unit,
    onOpenWebUrl: (String) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val available = item.inStock && item.stockCount > 0
    val isDropship = item.fulfillmentType == "DROPSHIP"

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (item.featured) 1.5.dp else 1.dp,
            color = if (item.featured) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                        Text(item.category, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                    }
                    Surface(
                        color = if (isDropship) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (isDropship) "DROPSHIP" else "PICKUP",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                Text(
                    text = formatCentsUsd(item.priceCents),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(item.name, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Sold by ${item.sellerName} • ${item.supplierName} (${item.shippingEstimate})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )

            if (item.description.isNotBlank()) {
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildString {
                        append(if (available) "${item.stockCount} available" else "Out of stock")
                        if (item.poolSharePercent > 0) append(" • ${item.poolSharePercent}% to Common Pool")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (available) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
                )
                if (canManage) {
                    Row {
                        IconButton(onClick = onEdit, modifier = Modifier.testTag("edit_shop_item_${item.id}")) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Product", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_shop_item_${item.id}")) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Product", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (!canManage) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onAddToBag,
                        enabled = available,
                        modifier = Modifier.weight(1f).testTag("add_to_bag_${item.id}")
                    ) {
                        Icon(Icons.Default.AddShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (available) "Add to Bag" else "Out of Stock")
                    }
                    OutlinedButton(onClick = { onOpenWebUrl(item.productUrl) }) {
                        Icon(Icons.Default.OpenInNew, contentDescription = "External Payment or Product Link", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyShopCatalogCard(
    isSellerView: Boolean,
    onAddProduct: () -> Unit,
    onLoadStarterCatalog: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Default.Storefront, contentDescription = null, modifier = Modifier.size(52.dp), tint = MaterialTheme.colorScheme.secondary)
            Text(if (isSellerView) "You Haven't Listed Any Products Yet" else "Ministry Storefront Ready", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "List your own dropship merchandise, books, or study guides, or load starter Will of the Son items.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onAddProduct) { Text("List a Dropship Product") }
            if (!isSellerView) {
                OutlinedButton(onClick = onLoadStarterCatalog, modifier = Modifier.testTag("seed_shop_catalog_button")) {
                    Text("Load Starter Ministry Catalog")
                }
            }
        }
    }
}

@Composable
private fun MemberOrderCard(
    order: ShopOrder,
    onOpenGateway: () -> Unit,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(order.fulfillmentMethod, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(order.status, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(order.itemsSummary, style = MaterialTheme.typography.titleSmall)
            Text(
                text = "${order.itemCount} item(s) • Total ${formatCentsUsd(order.totalCents)}" +
                    if (order.poolContributionCents > 0) " (${formatCentsUsd(order.poolContributionCents)} to Pool)" else "",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (order.shippingAddress.isNotBlank()) {
                Text("Ship to: ${order.shippingAddress}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenGateway) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Pay Gateway")
                }
                if (order.status == "PENDING") {
                    OutlinedButton(onClick = onCancel) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
private fun SellerOrdersPanel(
    orders: List<ShopOrder>,
    onUpdateStatus: (String, String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Incoming Orders to Fulfill (${orders.size})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            orders.take(6).forEach { order ->
                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(10.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(order.customerName, fontWeight = FontWeight.Bold)
                            Text("${formatCentsUsd(order.totalCents)} • ${order.status}", style = MaterialTheme.typography.labelMedium)
                        }
                        Text(order.itemsSummary, style = MaterialTheme.typography.bodySmall)
                        if (order.shippingAddress.isNotBlank()) {
                            Text("Ship: ${order.shippingAddress}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf("SHIPPED", "READY", "COMPLETED", "CANCELLED")) { nextStatus ->
                                FilterChip(
                                    selected = order.status == nextStatus,
                                    onClick = { onUpdateStatus(order.id, nextStatus) },
                                    label = { Text(nextStatus) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
