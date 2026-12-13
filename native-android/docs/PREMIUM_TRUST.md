# Premium review

## What the Android client does

- **Access.** A story download still finishes before the pass check. A rejected guest open or a successful server response refusing access with zero balance can show the limit. Transport and storage errors offer a retry. Opened stories come from the owner's unlock list. Premium-only reads do not create permanent unlocks. The reset clock uses the device time zone.
- **Pricing.** Guest previews query Play directly using the Billing library already supplied by RevenueCat. They never call RevenueCat login or purchase. Signed-in offers come from `energy_premium_v1`. Both paths match `monthly:monthly-base` and `yearly:yearly-base` from the repository's existing setup notes. There is no local price table.
- **Offer policy.** Prefer the longest returned eligible free period leading directly to the recurring full price, otherwise use the base plan. Exclude ignored offers, installments, prepaid and unrecognized schedules, including multi-step paid introductions. The selected RevenueCat subscription option carries the same Play token as the rendered phases. Signing in preserves the plan and story, reloads offers and requires a new tap. If that plan disappears, there is no automatic substitution.
- **Annual comparison.** Use only two positive prices in the same currency. Round the monthly equivalent up to the currency's minor unit and round the percentage saved against twelve monthly payments down to a whole percent. Hide nonpositive savings.
- **Payment.** Only the server grants access. A pending order is retained in the owner's energy file with its plan, source and intended story. A fresh server response confirming access consumes the marker. So does an answer from Google Play that lists no order, once the server reports no Premium. Restore has its own quiet success and no-match states. The account shows the server-confirmed end of access. RevenueCat's billing issue timestamp can trigger a Play recovery link. No payment diagnosis is inferred from expiry or network failure.
- **Reminder.** The pre-checkout date assumes an immediate start. After checkout, offer an unchecked reminder only when notifications are permitted, RevenueCat reports an active renewing trial, and its expiry matches verified access. A separate inexact alarm shares the learning reminder receiver. At delivery it checks permission, owner, session, recorded opt-in and fresh RevenueCat status again. It skips stale, cancelled, expired or unverifiable reminders. The notification opens Play subscription management.
- **First finish.** Use the existing committed first reading event in the owner's learning database. Only its result session can display the card. No new database migration or consent-dependent display flag.
- **Measurement.** A rendered priced offer is required for a view. ProductMetrics retains the existing consent gate. The only new parameters are fixed source and plan values. No catalog, account or transaction identifiers are sent.

## Code map

| Area | Files under app/src |
| --- | --- |
| Offers and verification | monetization/GuestPrices.kt, PremiumPlans.kt, PremiumBilling.kt, MonetizationViewModel.kt, EnergyRepository.kt |
| Screens and navigation | ui/EnergyUi.kt, PremiumCards.kt, TalesApp.kt, AccountScreen.kt, LearningJourney.kt |
| First completion | data/LearningStore.kt, LearningViewModel.kt |
| Notifications | ui/TrialReminder.kt, LearningReminders.kt |
| Measurement | analytics/ProductMetrics.kt, ProductAnalytics.kt |
| Copy | main/res/values*/monetization.xml, including the generated Turkish mirror |
| JVM | PremiumPlansTest, ProductMetricsTest, MonetizationConsentTest |
| Device | PremiumExperienceTest, EnergyExperienceTest, EnergyRepositoryDeviceTest, ReleaseUiLayoutTest, ProductLearningSignalsTest |

## Release checks still needed

The weakest point is the boundary between a pending Play order and the server's account-level access flag. The server does not identify a particular order or distinguish pending, declined, cancelled, grace and hold. A payment cancelled outside the app is therefore settled only when Google Play answers that it lists no order for the owner and the server says there is no Premium; a failed or missing answer keeps it pending. A completed purchase on another device can change the same account flag. No client timeout should invite a second payment.

1. In a Play license-test build, compare the guest and signed-in prices against the purchase sheet for both plans. Exercise trial eligibility changes, store account changes, declined payment, cancellation, delayed approval, restore and process death. Verify the requested story, including the listen path, opens from the confirmation. Check cancellation with a reminder already scheduled.
2. Exercise 320 dp, landscape, 200% font size, dark theme, RTL, TalkBack and reduced motion on devices. Review translations with native speakers. Verify a pending payment and an offline access failure never display a buy prompt.
3. For a later server change, expose verified subscription lifecycle, renewal, original charge boundary, grace expiry and a safe pending-order reconciliation result per account. Preserve server authority and keep any reconciliation identifiers out of analytics. Consider server-backed first-invitation history if simultaneous offline devices need global deduplication.
4. In Play and RevenueCat, review product and entitlement mappings, renewal recovery settings and webhook coverage. Configure only tested offer schedules and check localized subscription disclosures before enabling promotions. No price, offer, store copy, service, version or signing change is part of this work.

## Local verification

The default debug build disables monetization. The existing `-PmonetizationPreview=true` switch enables the guest flow without changing any project settings. This clone has no debug Supabase or Google sign-in settings, so the preview cannot complete an authenticated checkout. Real prices still depend on Play returning the products for the installed build and store account.

Offline debug assembly and Android test compilation passed. The JVM suite ran 182 tests with no failures or skips. Debug lint finished with 0 errors and 99 warnings. Both repository and localization checks passed, including 743 UI resources per language. The repository tool reads the Git index, so the same checks were also applied to the changed and untracked files. No emulator or live provider was used.
