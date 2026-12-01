# Backend verification gate (Issue #17)

One command proves the whole backend:

```bash
cd backend
./mvnw verify
```

It runs every test under `backend/src/test/java` against disposable in-memory
H2 databases (and temp directories for uploads). It never opens
`backend/data/donornexa.mv.db`. The gate must pass twice in a row with no
retries; there are no `Thread.sleep` calls in the test sources.

## Race tests

Every two-thread contention test goes through `ConcurrencyTestHarness`
(`support/ConcurrencyTestHarness.java`). Both workers check in at a *ready*
latch, and only then does the *start* latch release them together. Tests that
need one thread to be parked on a row lock use
`ConcurrencyTestHarness.awaitContendedState`, which polls the thread state with
a deadline instead of sleeping.

## CEP section 5 rules to tests

Paths are relative to `backend/src/test/java/org/donornexa/backend/`.

| CEP rule | Test class | Test methods |
|---|---|---|
| Blood compatibility (full ABO/Rh, data driven) | `service/MatchingServiceIntegrationTest` | `compatibilityQueryMatchesAllSixtyFourDirectedPairsInSeedData` |
| Donor eligibility (18-60, 50 kg, available, active, 90-day cool-down) | `service/DonorEligibilityServiceTest` | `rejectsDonorOneDayBeforeEighteenthBirthday`, `acceptsDonorExactlyEighteenYearsOld`, `acceptsDonorExactlySixtyYearsOld`, `rejectsDonorSixtyOneYearsOld`, `rejectsWeightBelowFiftyKilograms`, `acceptsWeightOfExactlyFiftyKilograms`, `rejectsUnavailableDonor`, `rejectsDonorWithInactiveAccount`, `rejectsDonationEightyNineDaysAgo`, `acceptsDonationExactlyNinetyDaysAgo`, `eligibleDateUsesConfiguredCooldown`, `rejectsFutureDonationDate` |
| | `DonorEligibilityEnforcementTest` | `rejectsInvalidRegistrationWithoutRows`, `acceptsBoundaryProfilesAndUnavailableRegistration`, `rejectsUpdatesAndRollsBackAllProfileChanges`, `inactiveAccountCannotUpdateProfile`, `cooldownGatesMatchingButNotProfileMaintenance` |
| | `EligibilityConfigurationTest` | `defaultsToNinetyDays`, `propertyOverrideChangesEligibilityWithoutCodeChanges`, `rejectsNonpositiveConfiguration` |
| | `service/AdminOperationsServiceIntegrationTest` | `citiesCrudProtectsCitiesInUseAndDynamicCooldownChangesEligibilityWithoutRestart` (admin-configurable cool-down) |
| Ranking score and Top-N, wider Critical pool | `service/MatchingServiceIntegrationTest` | `ranksWithOneFinalRoundingAndIgnoresPendingAndWithdrawnHistory`, `criticalRequestUsesLargerConfiguredPoolAndStableDonorIdTieBreak`, `excludesUnavailableAndInactiveDonorsAndAwardsCityBonus`, `replayReturnsExistingBatchWithoutDuplicatingWrites` |
| | `MatchingPropertiesTest` | `defaultsToFiveStandardAndTenCriticalOffers`, `supportsConfiguredLimits`, `rejectsCriticalLimitThatDoesNotExceedStandardLimit` |
| Concurrency safety (no over-allocation, rollback on failure) | `service/MatchResponseServiceIntegrationTest` | `concurrentAcceptsOnLastUnitAllowOnlyOneWinner`, `blockedAcceptFailsAndNeverRevivesRequestExpiredWhileWaitingOnLock`, `failureAfterAuditInsertRollsBackMatchAndAuditTogether` |
| | `service/MatchingServiceIntegrationTest` | `concurrentCallsForOneRequestSerializeAndCreateOnlyOneBatch`, `matchNotificationAndAuditRollBackTogetherWhenAuditContextIsInvalid` |
| | `service/DonationCompletionServiceIntegrationTest` | `concurrentCompletionsOnSameMatchAllowOnlyOneDonationAndInventoryCredit`, `concurrentCompletionsOnLastUnitAllowOnlyOneWinner`, `failureAfterInsertRollsBackDonationInventoryRequestAndTriggerTogether` |
| | `service/BloodRequestServiceIntegrationTest` | `concurrentCriticalCreatesWithTwoOpenYieldOnlyOneWinner`, `failureAfterAuditRollsBackRequestAuditAndMatchesTogether` |
| | `service/HospitalRequestLifecycleServiceIntegrationTest` | `concurrentCancelAndExpiryYieldSingleTerminalState`, `blockedCancelFailsWhenExpiryWinsLockAndNeverRevivesExpiredRequest`, `failureAfterAuditRollsBackStatusMatchesAndTrust` |
| Auto-expiry (requests to EXPIRED, unanswered offers to NO_RESPONSE) | `service/RequestExpiryServiceIntegrationTest` | `sweepExpiresOnlyOverdueOpenRequestsAndResolvesOnlyPendingMatches`, `sweepIsIdempotent`, `auditFailureRollsBackRequestMatchesAndAuditRows`, `acceptWaitingOnExpiryLockFailsAndCannotReviveExpiredRequest`, `overdueRequestCannotBeAcceptedBeforeTheSweepRuns` |
| | `scheduling/RequestExpirySchedulerTest` | `delegatesScheduledWorkToTheTransactionalService` |
| Privacy control (contact revealed only after acceptance, reveal audited) | `ContactRevealControllerApiTest` | `preAcceptMatchListHidesPhoneAndEmailInRawJsonAndRejectsPreAcceptReveal`, `revealEnforcesOwnershipAndRolesAndAuditsAfterAccept` |
| | `service/ContactRevealServiceIntegrationTest` | `revealFailsClosedWhenAuditWriteFails`, `revealRejectsNonAcceptedAndCrossRequestMatchesWithoutAuditing`, `revealSucceedsForAcceptedMatchAndWritesPiiFreeAuditRow` |
| | `PublicBoardControllerApiTest` | `publicEndpointsReturnExactSchemaWithoutAuthAndNeverLeakNotesOrPatientDetails` |
| Anti-misuse (max 3 open Critical, cancellations lower trust) | `service/BloodRequestServiceIntegrationTest` | `enforcesMaxThreeOpenCriticalRequestsAndFreesSlotOnTerminalStatus`, `concurrentCriticalCreatesWithTwoOpenYieldOnlyOneWinner` |
| | `service/HospitalRequestLifecycleServiceIntegrationTest` | `cancelWithNoAcceptedMatchesLeavesTrustUnchangedAndWithdrawsPendingOffers`, `cancelWithAcceptedMatchesDecrementsTrustOnceAndFloorsAtZero`, `cancelRejectsPastDeadlineAndTerminalRequests` |
| | `HospitalRequestLifecycleControllerApiTest` | `closeAndCancelEnforceOwnershipAuthDeadlineAndTrustPenalty` |
| Audit trail (every status change, user/action/old/new/IP/time) | `service/AuditServiceIntegrationTest` | `recordsPersistedOldStatusRatherThanMisleadingInput`, `failureAfterPhysicalAuditInsertRollsBackBothWrites`, `failedAuditInsertPreventsStatusCommit`, `caughtAuditFailureStillMarksCallerTransactionForRollback`, `supportsAllFourEntityTypes`, `systemExpiryHasNoUserOrIpAndRemainsVisibleInActorLookup`, `creationAllowsNullOldStatus`, `refusesStandaloneAuditWrites`, `refusesFabricatedSystemIp` |
| | `service/AdminListServiceIntegrationTest` | `partialCaseInsensitiveSearchAndAuditLogIncludeSystemAndOldNewValues` |

## Database objects (CEP sections 7d and 7g)

| Object | Test class | Test methods |
|---|---|---|
| Trigger `trg_donations_after_insert` | `SchemaMigrationTest` | `enforcesUniqueMatchAndFiresDonationTriggerInV8` |
| | `service/DonationCompletionServiceIntegrationTest` | `directSqlTriggerAdvancesOnlyWhenLaterAndRollsBackWithTransaction`, `completeCreditsInventoryUpdatesTriggerAndFlipsFulfilledOnlyWhenUnitsCovered` |
| View `v_request_fulfilment` | `repository/ReportQueryRepositoryIntegrationTest` | `viewExistsInInformationSchemaAndFlywayReapplyIsIdempotent`, `viewTracksZeroPartialAndFullDonationsAndGroupAggregates` |
| Schema, constraints, migrations | `SchemaMigrationTest` | `createsCompleteSchemaAndSkipsAppliedMigrations`, `upgradesExistingRowsWithoutLosingCityOrAuditHistory`, `enforcesWorkflowConstraintsAndDeletionPolicies`, `cascadesDisposableProfilesAndOffersButRetainsAuditRecords` |
| Default accounts (V12) | `DefaultSeedMigrationTest` | `seedsAdminDonorAndVerifiedHospitalWithWorkingLoginsAndMatching` |

## Security, validation and hardening

| Concern | Test class | Test methods |
|---|---|---|
| Authentication, sessions, CSRF, RBAC, session revocation | `SessionSecurityTest` | `publicRoutesAndSecurityErrorsHaveTheExpectedContract`, `loginNormalizesEmailMigratesSessionAndLogoutRevokesIt`, `wrongMissingAndInactiveAccountsReturnTheSameGenericLoginError`, `csrfProtectsLoginRegistrationAndProfileUpdatesWithoutMutations`, `donorOwnershipIsScopedAndRegistrationCannotEscalatePrivileges`, `rolesAndHospitalVerificationGuardFutureWorkflows`, `blockedAndDeletedAccountsImmediatelyLoseTheirSessions` |
| Cookie flags, H2 console lockdown | `HttpsSessionCookieTest`, `LocalH2SecurityTest` | `httpsCookiesAreSecureAndConsoleStaysDisabledEvenWithDevActive`, `consoleExceptionIsConfinedToLoopbackDevAndDoesNotDisableApiCsrf` |
| Input validation (CNIC, mobile, email) | `DonorValidationApiTest` | `storesCanonicalDigitsAndDisplaysHyphensForCnicAndMobile`, `rejectsInvalidCnicWith400AndWithoutEchoingValue`, `rejectsInvalidMobileWith400AndWithoutEchoingValue`, `rejectsInvalidEmailServerSideWith400`, `rejectsDuplicateCanonicalCnicAcrossFormatsWith409AndAllowsNullCnic` |
| Uploads (photo, licence) | `DonorSelfServiceIntegrationTest`, `HospitalOnboardingIntegrationTest` | `photoUploadValidatesContentAndReplacementIsTransactional`, `rejectsMissingCsrfAndInvalidFilesWithoutDatabaseOrFileMutations` |
| CSV export (formula injection, RFC 4180) | `service/CsvExporterTest` | `neutralizesFormulaPrefixesBeforeQuoting`, `escapesCommasQuotesNewlinesAndNullsPerRfc4180` |
| | `service/AdminListServiceIntegrationTest` | `csvExportContainsAllFilteredRowsNeutralizesFormulasAndOmitsCnicAndPhone` |
| Admin RBAC, block/unblock, hospital verification | `AdminOperationsControllerApiTest`, `AdminListControllerApiTest`, `AdminStatsControllerApiTest` | `adminOperationsEnforceRbacKillLiveSessionsOnBlockVerifyHospitalsAndUpdateSettings`, `allListAndExportEndpointsEnforceAdminRoleRejectBadSortAndServeSafeCsv`, `statsEndpointsRequireAdminAndHandleZeroDataAndBadRangesCleanly` |
| Error pages and error log file | `ErrorHandlingApiTest`, `LoggingConfigTest` | `renders404And500AsJsonForApiAndHtmlForBrowserAndLogsErrors`, `errorLogFileWritesWarnAndErrorWithNoInfoEntries` |
