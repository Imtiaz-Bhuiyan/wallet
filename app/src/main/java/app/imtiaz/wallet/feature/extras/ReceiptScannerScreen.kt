package app.imtiaz.wallet.feature.extras

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.ReceiptOcrParser
import app.imtiaz.wallet.domain.ReceiptScanResult
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.time.LocalDate

/**
 * 100% On-Device Receipt Scanner using free locally running ML Kit OCR (Section 18).
 * Receipts are stored privately inside app internal storage (`filesDir/receipts/`).
 * Always requires explicit user review before creating a transaction.
 */
@Composable
fun ReceiptScannerScreen(
    prefs: UserPreferences,
    onBack: () -> Unit,
    onUseReviewedReceipt: (merchant: String, amountMinor: Long, date: LocalDate?, receiptPath: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing

    var scanning by remember { mutableStateOf(false) }
    var scanResult by remember { mutableStateOf<ReceiptScanResult?>(null) }
    var savedReceiptPath by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    var reviewMerchant by remember { mutableStateOf("") }
    var reviewAmount by remember { mutableStateOf("") }
    var reviewDate by remember { mutableStateOf<LocalDate?>(LocalDate.now()) }

    fun runLocalOcr(uri: Uri) {
        scanning = true
        errorMsg = null
        runCatching {
            // Copy receipt image privately into internal app storage
            val receiptsDir = File(context.filesDir, "receipts").apply { mkdirs() }
            val dest = File(receiptsDir, "receipt_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            }
            savedReceiptPath = dest.absolutePath

            val image = InputImage.fromFilePath(context, Uri.fromFile(dest))
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val lines = visionText.textBlocks.flatMap { block -> block.lines.map { it.text } }
                    val parsed = ReceiptOcrParser.parseLines(lines, prefs.defaultCurrency)
                    scanResult = parsed
                    reviewMerchant = parsed.merchant
                    reviewAmount = parsed.totalAmountMinor?.let {
                        MoneyMath.minorToBigDecimal(it, parsed.currencyCode).toPlainString()
                    }.orEmpty()
                    reviewDate = parsed.date ?: LocalDate.now()
                    scanning = false
                    recognizer.close()
                }
                .addOnFailureListener { e ->
                    errorMsg = "On-device OCR failed: ${e.message}"
                    scanning = false
                    recognizer.close()
                }
        }.onFailure { e ->
            errorMsg = "Unable to open image: ${e.message}"
            scanning = false
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) runLocalOcr(uri)
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = pendingCameraFile
        if (ok && file != null && file.exists()) {
            runLocalOcr(Uri.fromFile(file))
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = spacing.md, end = spacing.md, top = spacing.sm, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Outlined.ArrowBack, "Back", tint = colors.textPrimary)
                }
                Column {
                    Text("ON-DEVICE OCR // PRIVATE", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                    Text("Receipt Scanner", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                }
            }
        }

        item {
            BentoCard {
                Text("OFFLINE RECEIPT EXTRACTION", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Scan a receipt photo or pick one from your gallery. OCR runs completely locally on your device — no cloud uploads or paid APIs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    WalletActionButton(
                        text = "Take Photo",
                        icon = Icons.Outlined.PhotoCamera,
                        onClick = {
                            val camDir = File(context.cacheDir, "camera").apply { mkdirs() }
                            val file = File(camDir, "capture_${System.currentTimeMillis()}.jpg")
                            pendingCameraFile = file
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            takePicture.launch(uri)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    WalletActionButton(
                        text = "Pick Image",
                        icon = Icons.Outlined.PhotoLibrary,
                        containerColor = colors.elevated,
                        contentColor = colors.textPrimary,
                        onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (scanning) {
            item {
                BentoCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = colors.accent)
                        Text("Running on-device text recognition...", color = colors.textPrimary)
                    }
                }
            }
        }

        if (errorMsg != null) {
            item {
                BentoCard(containerColor = colors.expenseSurface, borderColor = null) {
                    Text(errorMsg!!, color = colors.expenseText)
                }
            }
        }

        if (scanResult != null) {
            item {
                BentoCard {
                    Text("REVIEW EXTRACTED DETAILS", style = WalletTextStyles.dotBadge, color = colors.incomeText)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = reviewMerchant,
                        onValueChange = { reviewMerchant = it },
                        label = { Text("Merchant") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = reviewAmount,
                        onValueChange = { reviewAmount = it },
                        label = { Text("Total amount (${prefs.defaultCurrency})") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Detected date: ${reviewDate ?: LocalDate.now()}", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    Spacer(Modifier.height(12.dp))
                    WalletActionButton(
                        text = "Continue to Add Transaction",
                        icon = Icons.Outlined.Check,
                        onClick = {
                            val minor = MoneyMath.parseToMinorUnits(reviewAmount, prefs.defaultCurrency) ?: 0L
                            onUseReviewedReceipt(reviewMerchant.trim(), minor, reviewDate, savedReceiptPath)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
