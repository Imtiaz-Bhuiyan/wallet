# Adding Bank Notification Parsers

Wallet's Auto Capture engine (`app/src/main/java/app/imtiaz/wallet/domain/NotificationParser.kt`) uses an extensible chain of `BankNotificationSubParser` implementations.

## How to Add a New Bank or Language

1. Implement `BankNotificationSubParser`:
   ```kotlin
   private class MyBankSubParser : BankNotificationSubParser {
       override val id = "my_bank"
       override fun supports(packageName: String, combinedText: String): Boolean =
           packageName == "com.example.bank"
       override fun parse(packageName: String, title: String, text: String): ParsedNotificationResult? {
           // Reuse NotificationParserEngine.extractAmountAndCurrency(...) so remaining balances,
           // card numbers, and dates are stripped automatically.
       }
   }
   ```
2. Register the parser in `NotificationParserEngine.parsers` above `GenericFinancialSubParser`.
3. Add synthetic unit tests in `NotificationParserAndDedupeTest.kt` covering:
   - Standard card payment
   - Incoming transfer / refund
   - Remaining balance line exclusion
   - OTP / login / declined rejection (handled globally before sub-parsers run)
4. Test interactively in **More → Auto Capture → Parser Lab** or using the companion `:test-bank-notifier` app on an emulator/device.
