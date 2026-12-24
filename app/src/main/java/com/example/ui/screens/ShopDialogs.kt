package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.CartLineItem
import com.example.data.ShopItem
import com.example.data.ShopRepository
import java.util.Locale

@Composable
fun CartCheckoutDialog(
    cart: List<CartLineItem>,
    totalCents: Int,
    poolShareCents: Int,
    shopUrl: String,
    onDismiss: () -> Unit,
    onIncrement: (ShopItem) -> Unit,
    onDecrement: (String) -> Unit,
    onRemove: (String) -> Unit,
    onSubmitOrder: (customerName: String, method: String, address: String, gatewayUrl: String, notes: String) -> Unit,
    onOpenWebGateway: (String) -> Unit
) {
    var customerName by remember { mutableStateOf("") }
    var fulfillmentMethod by remember { mutableStateOf("Dropship Delivery") }
    var shippingAddress by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val primaryGatewayUrl = cart.firstOrNull()?.item?.productUrl?.takeIf { it.isNotBlank() } ?: shopUrl

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ministry Shop Bag & Gateway") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (cart.isEmpty()) {
                    Text("Your Ministry Bag is empty.")
                } else {
                    cart.forEach { line ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(line.item.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${formatCentsUsd(line.item.priceCents)} • Seller: ${line.item.sellerName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onDecrement(line.item.id) }) {
                                    Icon(Icons.Default.Remove, contentDescription = "Decrease quantity")
                                }
                                Text("${line.quantity}", fontWeight = FontWeight.Bold)
                                IconButton(onClick = { onIncrement(line.item) }) {
                                    Icon(Icons.Default.Add, contentDescription = "Increase quantity")
                                }
                                IconButton(onClick = { onRemove(line.item.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove item", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        HorizontalDivider()
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Order Total", style = MaterialTheme.typography.titleMedium)
                        Text(
                            formatCentsUsd(totalCents),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (poolShareCents > 0) {
                        Text(
                            text = "Includes ${formatCentsUsd(poolShareCents)} pledged to the Common Assistance Pool.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    Text("Fulfillment", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ShopRepository.ALLOWED_FULFILLMENT_METHODS) { method ->
                            FilterChip(
                                selected = fulfillmentMethod == method,
                                onClick = { fulfillmentMethod = method },
                                label = { Text(method) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = customerName,
                        onValueChange = { customerName = it },
                        label = { Text("Buyer Name") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (fulfillmentMethod == "Dropship Delivery") {
                        OutlinedTextField(
                            value = shippingAddress,
                            onValueChange = { shippingAddress = it },
                            label = { Text("Shipping Address / City*") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Size / Delivery Notes (Optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = { onOpenWebGateway(primaryGatewayUrl) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Seller / Ministry Payment Gateway")
                    }
                }
            }
        },
        confirmButton = {
            if (cart.isNotEmpty()) {
                Button(
                    onClick = {
                        onSubmitOrder(customerName, fulfillmentMethod, shippingAddress, primaryGatewayUrl, notes)
                    },
                    modifier = Modifier.testTag("confirm_pickup_order_button")
                ) {
                    Text("Place Order")
                }
            } else {
                Button(onClick = { onOpenWebGateway(shopUrl) }) {
                    Text("Visit Web Store")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun ShopItemEditorDialog(
    itemToEdit: ShopItem?,
    defaultShopUrl: String,
    isAdminUser: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        sellerName: String,
        name: String,
        desc: String,
        category: String,
        fulfillmentType: String,
        supplierName: String,
        shippingEstimate: String,
        priceCents: Int,
        stock: Int,
        poolSharePercent: Int,
        inStock: Boolean,
        featured: Boolean,
        url: String
    ) -> Unit
) {
    var sellerName by remember { mutableStateOf(itemToEdit?.sellerName ?: "") }
    var name by remember { mutableStateOf(itemToEdit?.name ?: "") }
    var description by remember { mutableStateOf(itemToEdit?.description ?: "") }
    var category by remember { mutableStateOf(itemToEdit?.category ?: "Apparel") }
    var fulfillmentType by remember { mutableStateOf(itemToEdit?.fulfillmentType ?: "DROPSHIP") }
    var supplierName by remember { mutableStateOf(itemToEdit?.supplierName ?: "Printful / Dropship Partner") }
    var shippingEstimate by remember { mutableStateOf(itemToEdit?.shippingEstimate ?: "3-6 business days") }
    var priceDollars by remember {
        mutableStateOf(
            if (itemToEdit != null) String.format(Locale.US, "%.2f", itemToEdit.priceCents / 100.0) else "24.00"
        )
    }
    var stockText by remember { mutableStateOf((itemToEdit?.stockCount ?: 50).toString()) }
    var poolShareText by remember { mutableStateOf((itemToEdit?.poolSharePercent ?: 10).toString()) }
    var inStock by remember { mutableStateOf(itemToEdit?.inStock ?: true) }
    var featured by remember { mutableStateOf(itemToEdit?.featured ?: false) }
    var productUrl by remember { mutableStateOf(itemToEdit?.productUrl ?: defaultShopUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (itemToEdit == null) "List Dropship or Shop Product" else "Update Product") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Product Name*") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = sellerName,
                    onValueChange = { sellerName = it },
                    label = { Text("Your Seller / Store Name") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Fulfillment Model", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = fulfillmentType == "DROPSHIP",
                        onClick = { fulfillmentType = "DROPSHIP" },
                        label = { Text("Dropship") }
                    )
                    FilterChip(
                        selected = fulfillmentType == "CHURCH_PICKUP",
                        onClick = { fulfillmentType = "CHURCH_PICKUP" },
                        label = { Text("Church Pickup") }
                    )
                }
                OutlinedTextField(
                    value = supplierName,
                    onValueChange = { supplierName = it },
                    label = { Text("Supplier / Fulfillment Partner") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = shippingEstimate,
                    onValueChange = { shippingEstimate = it },
                    label = { Text("Shipping Window / Pickup Info") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Category", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ShopRepository.ALLOWED_CATEGORIES) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                OutlinedTextField(
                    value = priceDollars,
                    onValueChange = { priceDollars = it },
                    label = { Text("Price (USD)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = stockText,
                    onValueChange = { stockText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Inventory / Dropship Limit") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = poolShareText,
                    onValueChange = { poolShareText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("% Pledged to Common Assistance Pool (0-100)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = productUrl,
                    onValueChange = { productUrl = it },
                    label = { Text("HTTPS Payment / Supplier Checkout Link") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Available in Stock")
                    Switch(checked = inStock, onCheckedChange = { inStock = it })
                }
                if (isAdminUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Featured Highlight")
                        Switch(checked = featured, onCheckedChange = { featured = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val cents = ((priceDollars.toDoubleOrNull() ?: 0.0) * 100).toInt().coerceIn(0, 1000000)
                        val stock = stockText.toIntOrNull()?.coerceIn(0, 10000) ?: 10
                        val poolShare = poolShareText.toIntOrNull()?.coerceIn(0, 100) ?: 10
                        onSave(
                            sellerName,
                            name,
                            description,
                            category,
                            fulfillmentType,
                            supplierName,
                            shippingEstimate,
                            cents,
                            stock,
                            poolShare,
                            inStock,
                            featured,
                            productUrl
                        )
                    }
                }
            ) {
                Text("Publish Product")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
