# Backend test prune, documentation-portal

On 2026-12-12 the owner asked for the tests to be cut to what is absolutely required. A backend test
stays only if its failure would mean a real user-visible bug, data loss, or a security or privacy
hole that no other remaining test would catch. The KEEP rules this page cites:

1. security, auth, permissions, roles, privacy, two-step, and the Aadhaar flags (default off);
2. data integrity: migrations, writes, updates, deletes, sync and the offline queue, imports and exports, backups, uploads and media keys;
3. contracts between the clients and the backend, and the shared files kept in parity across the portals;
4. the trace engine conformance set and parity (not touched here);
5. one happy path and the key failure path of each critical journey;
6. one regression test per bug that reached production, when nothing else covers it;
7. the static guards the owner's rules need.

Everything else went: assertions on source text, copy and wording, layout and colour, framework or
library behaviour, helpers already exercised through a public path, exhaustive variants, the same
rule tested at several layers, and performance or query-count checks. Literal parametrize lists of
ordinary checks were cut to three representative cases, keeping a contrasting case where the list
held one; lists that are the only guard of a permission, deny-list, redaction or legal-floor datum
were left whole, and lists built from constants were not touched.

Counts are test functions (`def test_`), read from the syntax tree; parametrize cases are not counted.

## Before and after

| Area | Files before | Files after | Tests before | Tests after |
|---|---:|---:|---:|---:|
| Sign-in, passwords, two-step, providers and Aadhaar | 17 | 13 | 272 | 168 |
| Permissions, role ladder, access gate, rosters and privacy | 12 | 11 | 162 | 82 |
| Platform: rate limits, proxies, idempotency, bounds, exports, request contract | 35 | 27 | 241 | 96 |
| AI features, providers, model downloads and allowances | 12 | 12 | 225 | 67 |
| Transcription, consent, dictation and subtitles | 23 | 21 | 256 | 99 |
| Media, uploads, storage and signing | 19 | 18 | 184 | 82 |
| Questionnaire | 10 | 9 | 113 | 48 |
| Questionnaire v2, instruments, workbooks and interviews | 37 | 37 | 330 | 179 |
| Reports (A to O) | 4 | 4 | 47 | 17 |
| Data report, exports, packs, schedules and shares | 20 | 19 | 169 | 71 |
| Badges, designer roster, inspectors, oversight, census, usage and digests | 4 | 4 | 61 | 26 |
| Stages, custom sections, ratings, reviews, tasks and workshop scope | 17 | 17 | 190 | 71 |
| Record writes, replay, preconditions, completeness and reference carry | 8 | 8 | 83 | 37 |
| Vocabularies, provenance, ledger, measurements, rich text and tool links | 9 | 9 | 185 | 58 |
| Artisans, cards, duplicates, merges and crafts | 13 | 10 | 156 | 71 |
| Cross-portal identity, search, cards, codes, feeds and field voices | 12 | 12 | 217 | 98 |
| Search, datasets, mail, notifications, feedback and maps | 26 | 24 | 329 | 96 |
| Left untouched (owned by other lanes) | 21 | 21 | 174 | 174 |
| **Total, backend/tests** | **299** | **276** | **3394** | **1540** |

The script self-tests that CI runs by name were trimmed too and are counted separately:

| File | Tests before | Tests after | Kept, and why |
|---|---:|---:|---|
| scripts/tools/test_strip_comments.py | 36 | 11 | KEEP 7: one case per language family, the exclusions, lex errors and the repository sweep for the no-comments guard |
| scripts/ci/test_failing_first.py | 16 | 3 | KEEP 6: the proof verdicts of the failing-first runner (proven, proves nothing, fails at head) |
| scripts/release_gate/test_gate.py | 5 | 2 | KEEP 1: the release gate only reads and refuses a write before it is sent to production |

Left untouched on purpose: the data explorer endpoint tests (`test_data_explorer_*`, `test_data_overview.py`,
`test_data_locate_*`, `test_data_transcripts_*`, `test_data_status_containers.py`) belong to the
performance lane, and `test_trace_engine_parity.py` belongs to the trace engine parity lane.

## Shared files and support code

- Test files hashed by a shared manifest were edited in designer-portal and copied byte for byte to
  documentation-portal; `shared/transcription.sha256`, `shared/questionnaire.sha256`,
  `shared/field-voices.sha256` and `shared/data-report.sha256` were rewritten to match.
- Every module that declared an `anyio_backend` fixture still declares it, so async tests keep running on asyncio only.
- Removed because nothing reads them any more: `_REL_NS` in `report_fixtures.py` and the transcript fixtures
  `gemini_ask_uncited.json` and `gemini_translate_retry.json`.
- `conftest.py` now refuses a database connection at once when `DATABASE_URL` is not on this machine, as
  designer-portal's does, so a stray connection in the DB-less job fails fast instead of waiting out the pool timeout.
- `failing_first.json` and the targeted lists still name only tests that exist; every failing-first proof was kept.

## Sign-in, passwords, two-step, providers and Aadhaar

17 files and 272 tests before; 13 files and 168 tests after.

### Deleted files

- `test_first_login_backfill.py`: one-off backfill script (1 tests)
- `test_join_code_has_digit.py`: code format (1 tests)
- `test_phone_prefill.py`: form prefill display (4 tests)
- `test_session_details_conflict.py`: conflict helper covered by test_session_details_version_db (7 tests)

### Deleted tests

`test_aadhaar_fingerprint.py`

- `test_the_cross_portal_module_uses_this_key_and_this_column`: internal wiring
- `test_the_backfill_is_a_dry_run_by_default_idempotent_and_scrubs_history`: one-off backfill

`test_account_passwords.py`

- `test_a_withdrawn_link_says_so`: notice wording
- `test_the_password_link_mail_says_who_asked_and_carries_the_link`: notice wording
- `test_email_delivery_without_mail_is_refused_and_spends_nothing`: mail-off refusal
- `test_the_outbox_opens_the_seal_to_send_and_then_forgets_it`: same sealing rule as test 7
- `test_forgot_password_refuses_a_malformed_address`: connection limit and address format, covered by test 15
- `test_a_password_set_by_an_administrator_can_be_final`: optional final password
- `test_every_allowed_route_is_a_route_this_api_publishes`: route table meta check
- `test_the_access_list_can_create_the_account_with_a_password`: access-list creation variants
- `test_the_access_list_without_a_password_creates_no_account`: access-list creation variants
- `test_users_create_defaults_to_a_temporary_password`: access-list creation variants
- `test_a_provider_only_account_has_no_password_and_is_admitted`: provider-only account variants
- `test_a_provider_only_account_can_be_emailed_a_link_after_it_exists`: provider-only account variants
- `test_a_link_that_cannot_be_mailed_leaves_the_account_standing`: provider-only account variants
- `test_a_request_that_does_not_say_how_they_sign_in_is_refused`: body shape detail
- `test_this_repository_keeps_no_per_role_list`: source-shape check
- `test_a_password_account_that_never_signed_in_gets_a_72_hour_invitation_whenever_it_was_made`: invitation lifetime variant of test 41
- `test_every_sign_in_moves_the_last_sign_in_and_the_users_screen_receives_it`: last sign-in display

`test_account_security_review.py`

- `test_the_client_key_is_never_the_entry_a_client_types`: forwarded-address trust, covered by test_forwarded_client_trust
- `test_a_typed_forwarded_address_does_not_buy_a_fresh_allowance`: forwarded-address trust, covered by test_forwarded_client_trust
- `test_self_service_links_do_not_spend_the_administrators_budget`: budget bookkeeping
- `test_administrators_links_do_not_spend_the_self_service_budget`: budget bookkeeping
- `test_a_link_redemption_tells_the_owner`: notification variants
- `test_no_notice_is_queued_while_mail_is_off`: notification variants

`test_auth_library_swap.py`

- `test_a_token_from_this_module_has_the_shape_python_jose_gave_one`: token shape
- `test_an_enormous_sign_in_body_is_a_wrong_password_not_a_crash`: oversized and missing input variants
- `test_a_missing_stored_hash_is_simply_false`: oversized and missing input variants
- `test_signing_in_has_no_ceiling_at_all`: oversized and missing input variants
- `test_a_new_hash_costs_what_a_passlib_hash_cost`: hash cost
- `test_changing_a_password_applies_the_same_rule_and_leaves_absent_alone`: same rule as test 18

`test_auth_limitations.py`

- `test_a_key_is_an_id_and_thirty_two_bytes`: key shape
- `test_without_a_key_the_legacy_key_is_used_and_said_out_loud`: legacy-key log line
- `test_the_backfill_counts_by_default_writes_with_apply_and_is_idempotent`: backfill script
- `test_the_backfill_can_mint_a_key_without_any_configuration`: backfill script
- `test_the_key_is_documented_and_wired_into_the_deploy`: source-text checks of the deploy
- `test_the_deploy_pins_two_hops_only_after_checking_the_cloudfront_lock`: source-text checks of the deploy
- `test_the_deploy_never_loses_a_two_step_key`: source-text checks of the deploy
- `test_a_google_token_the_server_cannot_verify_is_a_400_never_a_401`: status code and wording
- `test_the_refusal_names_the_account_s_own_provider`: status code and wording
- `test_a_stale_microsoft_token_is_refused`: same rule as test 9
- `test_a_password_change_is_untouched_by_the_provider_rule`: no-op paths
- `test_a_mistyped_code_never_spends_a_microsoft_sign_in`: no-op paths
- `test_trusted_proxy_hops_defaults_to_cloudfront_then_nginx`: proxy config defaults
- `test_the_default_keys_on_the_viewer_cloudfront_saw`: proxy config defaults

`test_auth_roster_standing.py`

- `test_the_master_admin_may_still_list_and_promote_an_admin`: allowed path
- `test_a_report_share_link_serves_while_its_owner_is_admitted`: happy paths
- `test_a_password_link_from_an_admitted_issuer_still_works`: happy paths
- `test_password_checks_run_off_the_event_loop`: event-loop placement, performance
- `test_the_rate_limit_key_ignores_a_spoofed_leftmost_forwarded_address`: forwarded-address trust, covered by test_forwarded_client_trust

`test_oidc_sign_in.py`

- `test_keys_are_cached_and_refetched_only_for_an_unknown_key`: key cache
- `test_a_malformed_token_is_refused`: malformed variants of test 6
- `test_a_tenant_named_by_domain_turns_microsoft_off_rather_than_guessing`: config edge
- `test_a_personal_microsoft_address_is_verified_and_only_lower_cased`: address case folding
- `test_microsoft_redemption_goes_to_the_configured_tenant`: tenant routing
- `test_redirect_uris`: redirect URI list

`test_oidc_sign_in_admission.py`

- `test_an_admitted_yahoo_address_gets_an_account`: provider variant of test 1
- `test_a_google_account_keeps_google_as_its_provider`: avatar and provider display
- `test_an_unconfigured_provider_is_not_available`: config edge

`test_session_details_version_db.py`

- `test_a_stale_edit_whose_every_field_already_matches_is_applied`: no-op variant

`test_signin_role_contract.py`

- `test_the_module_speaks_the_contracts_copy`: copy
- `test_every_admin_screen_says_new_accounts_only`: copy
- `test_a_change_of_role_writes_one_audit_entry_and_an_echo_writes_none`: audit entry count

`test_signin_role_once.py`

- `test_the_master_admin_address_is_still_restored`: variants of the same rule
- `test_the_users_patch_is_the_door_that_audits_a_change_of_role`: variants of the same rule
- `test_adding_an_address_never_writes_an_account_and_says_when_it_keeps_its_role`: variants of the same rule

`test_two_factor.py`

- `test_a_new_secret_is_160_bits_of_unpadded_base32`: code and secret formats
- `test_recovery_codes_have_one_shape_and_one_canonical_form`: code and secret formats
- `test_the_otpauth_uri_and_qr_code`: code and secret formats
- `test_an_account_without_it_signs_in_as_before`: no-2FA path
- `test_new_recovery_codes_replace_the_old_ones`: recovery code rotation
- `test_the_users_list_shows_the_badge_and_no_secret`: list badge
- `test_an_admin_without_it_mints_on_the_password_alone`: allowed path
- `test_sign_in_says_too_many_attempts_only_when_every_way_in_is_locked`: messages and notification
- `test_the_owner_is_emailed_once_when_a_lock_is_written`: messages and notification
- `test_a_lapsed_lock_lets_the_right_code_in_and_resets_the_budget`: lockout timing variants
- `test_a_claim_outside_the_window_starts_a_new_one`: lockout timing variants
- `test_lockouts_escalate_once_per_lock`: lockout timing variants
- `test_the_lockout_count_decays_a_day_after_the_last_lock`: lockout timing variants
- `test_a_pending_setup_reads_as_off_and_pending`: pending timing variants
- `test_a_pending_only_account_signs_in_without_a_challenge`: pending timing variants
- `test_a_setup_older_than_fifteen_minutes_is_cleared_and_cannot_be_enabled`: pending timing variants
- `test_the_status_read_clears_a_stale_pending_secret`: pending timing variants
- `test_a_setup_inside_fifteen_minutes_still_enables`: pending timing variants
- `test_a_legacy_pending_secret_without_a_stamp_is_not_live`: pending timing variants

`test_user_identity_cache.py`

- `test_an_authenticated_request_costs_one_query_cold_and_none_warm`: query counts, performance
- `test_a_burst_of_concurrent_cold_requests_costs_one_query_not_twenty`: query counts, performance
- `test_turning_the_cache_off_restores_a_query_per_request`: query counts, performance
- `test_the_cache_is_capped_and_evicts_the_least_recently_used_identity`: cache housekeeping
- `test_an_expired_entry_is_dropped_rather_than_left_to_accumulate`: cache housekeeping
- `test_no_future_outlives_the_request_that_created_it`: cache housekeeping

### Parametrize lists cut down

- `test_two_factor.py::test_rfc_6238_appendix_b_sha1_vectors`: 6 to 3 cases

### Kept

- `test_aadhaar_fingerprint.py`: KEEP 3: the fingerprint formula is the cross-portal code; KEEP 1: one fingerprint per number, nothing stored without the key; KEEP 2: sealing, lookups, duplicate guard and edits store the fingerprint only; KEEP 1: every viewer and export sees the mask; logs are redacted; KEEP 2: the drop migration ships guarded; 13 of 15 tests kept
- `test_account_passwords.py`: KEEP 1: the account never shows the hash and only to the list's readers; KEEP 1: links set passwords, end sessions, never skip two-step, and only the right issuers mint them; KEEP 1: forgot password does not enumerate, end sessions or trust the host, and is capped; KEEP 1: password changes, provider-only first passwords and temporary passwords; KEEP 1: sign-out everywhere and turning off two-step end sessions; KEEP 1: forged tokens fail, sessions are bound, temporary passwords are never logged; KEEP 1: who may add whom, duplicates refused, all or nothing; KEEP 1: a used account gets a two-hour reset; KEEP 1: forgot password limits each connection; 25 of 42 tests kept
- `test_account_security_review.py`: KEEP 1: wrong passwords spend one shared, capped budget; KEEP 1: changes end old sessions and a first password asks for the second factor; KEEP 1: password writes alert the owner and the old address; KEEP 1: address changes and master-admin resets are refused; KEEP 1: unknown addresses answer and cost like real ones; 12 of 18 tests kept
- `test_auth_library_swap.py`: KEEP 1: existing session and dataset tokens still work with their scope; KEEP 1: only the configured algorithm and key; unsigned, confused and incomplete tokens refused; KEEP 2: every stored hash still verifies; KEEP 1: NUL bytes and malformed hashes never match; KEEP 2: passwords bcrypt cannot store are refused; KEEP 1: an expired token is refused; 14 of 20 tests kept
- `test_auth_limitations.py`: KEEP 1: malformed keys stop the API unprinted; secrets are sealed and resealed under the key; KEEP 1: stale or foreign provider proofs are refused; fresh ones set the first password; KEEP 1: the first-password code budget and locks; KEEP 1: a stand-in for sign-in is no session; 9 of 23 tests kept
- `test_auth_roster_standing.py`: KEEP 1: nobody raises an account to or above their own tier or bars a peer; KEEP 1: a bar ends sessions and cannot be dodged by a password change; KEEP 1: suspended owners lose dataset tokens and share links; KEEP 1: an email change withdraws the old address; KEEP 1: rate-limit keys cannot be rotated or forged; KEEP 1: links die with their issuer; KEEP 1: the digest skips a suspended admin; 16 of 21 tests kept
- `test_oidc_sign_in.py`: KEEP 1: genuine Microsoft and Yahoo tokens are accepted; KEEP 1: keys, algorithms, payloads, audiences, issuers and tenants are enforced; KEEP 1: expiry, future tokens and nonces; KEEP 1: only verified addresses; KEEP 1: code redemption, no logged credential, unconfigured providers, one credential per body; 21 of 27 tests kept
- `test_oidc_sign_in_admission.py`: KEEP 1: only admitted, verified, unsuspended addresses get accounts; KEEP 1: existing accounts keep their grants; no mailbox folding; forged tokens say nothing; 7 of 10 tests kept
- `test_session_details_version_db.py`: KEEP 2: stale edits are refused per field and unrelated writes do not block; 4 of 5 tests kept
- `test_signin_role_contract.py`: KEEP 3: the shared sign-in role vectors; KEEP 3: the sibling portal carries the same rule; 4 of 7 tests kept
- `test_signin_role_once.py`: KEEP 1: sign-in never writes a role from the list; 4 of 7 tests kept
- `test_two_factor.py`: KEEP 1: RFC vectors, the window, encrypted secrets; KEEP 1: setup, challenges, replay and recovery codes; KEEP 1: provider sign-ins are challenged; KEEP 1: turning it off needs proof; KEEP 1: who may reset; KEEP 1: dataset tokens need the second factor; KEEP 1: lockouts and guess budgets; KEEP 1: no secret field is ever encoded; KEEP 1: cancel discards, never touches an enabled secret, needs a session; 32 of 51 tests kept
- `test_user_identity_cache.py`: KEEP 1: demotions, deletions and revocations reach the cache; the token role never authorises; KEEP 1: every user-row writer invalidates the cache; 7 of 13 tests kept

## Permissions, role ladder, access gate, rosters and privacy

12 files and 162 tests before; 11 files and 82 tests after.

### Deleted files

- `test_client_refusals.py`: log-reader ops tooling, no user-facing behaviour (5 tests)

### Deleted tests

`test_access_roster_admin.py`

- `test_the_count_counts_only_pending`: count display
- `test_the_count_route_is_not_swallowed_by_the_id_route`: route ordering
- `test_the_joining_date_survives_a_suspension_and_a_restore`: joining date display
- `test_creating_an_account_admits_it`: admit side effects covered by test 4
- `test_renaming_an_account_admits_the_new_address`: admit side effects covered by test 4
- `test_the_roster_shows_the_accounts_live_tier_beside_the_granted_one`: list display
- `test_an_admitted_address_with_no_account_shows_as_such`: list display
- `test_a_change_of_role_on_manage_users_writes_the_audit_entry`: audit entry detail

`test_access_roster_gate.py`

- `test_pending_and_wrong_password_are_different_answers`: refusal wording
- `test_rejected_and_suspended_each_get_their_own_words`: refusal wording
- `test_an_active_row_admits`: same rule as test 4
- `test_the_first_sign_in_is_stamped_once`: first sign-in stamp
- `test_the_master_admin_signs_in_through_a_suspended_row`: master admin variants of test 7
- `test_a_second_master_admin_is_exempt_by_role`: master admin variants of test 7
- `test_an_admitted_google_address_is_provisioned_at_its_granted_tier`: provisioning happy path
- `test_the_ceiling_does_not_stop_an_existing_row_from_counting`: ceiling variant
- `test_the_kill_switch_restores_the_previous_behaviour`: kill-switch plumbing

`test_access_roster_grandfathering.py`

- `test_the_backfill_admits_one_row_per_existing_account`: same as test 2
- `test_the_joining_date_is_the_accounts_own_creation_date`: joining date display
- `test_the_backfill_does_not_filter_by_role`: same as test 2

`test_content_admin_parity.py`

- `test_the_web_carries_the_same_set`: source-text checks of the clients and the sibling
- `test_the_handset_carries_the_same_set`: source-text checks of the clients and the sibling
- `test_the_sibling_portal_carries_the_same_set`: source-text checks of the clients and the sibling

`test_identity_masking.py`

- `test_the_registry_masks_both_identity_numbers`: same as test 2
- `test_an_artisan_with_no_card_shows_no_card_row`: empty-card display
- `test_the_card_number_validator_would_have_accepted_its_own_mask`: internals covered by test 8
- `test_the_update_schema_hands_a_masked_number_on_untouched`: internals covered by test 8
- `test_the_response_shows_that_editor_masks_in_the_first_place`: internals covered by test 8

`test_permission_matrix.py`

- `test_a_typed_craft_name_never_mints_a_craft`: covered by test_craft_catalogue_api
- `test_a_researcher_opens_all_four_record_types`: allowed paths
- `test_a_volunteer_still_attaches_media_to_an_existing_record`: allowed paths
- `test_a_volunteer_still_answers_an_interview_that_already_exists`: allowed paths
- `test_a_volunteer_still_comments_on_an_existing_record`: allowed paths
- `test_a_professor_builds_a_questionnaire_and_so_does_a_granted_researcher`: allowed paths
- `test_an_admin_chooses_the_default_and_binds_a_workshop`: allowed paths
- `test_a_form_author_reaches_the_workbook_upload_handler`: allowed paths
- `test_the_questionnaire_grant_opens_the_workbook_door`: allowed paths
- `test_the_admin_narrowing_did_not_leak_onto_the_authors_section_builder`: route and narrowing details
- `test_the_pro_forma_path_is_not_swallowed_by_an_id_route`: route and narrowing details
- `test_a_ministry_admin_edits_and_reuploads_any_form_but_does_not_author_new_ones`: route and narrowing details
- `test_a_professor_edits_the_work_of_everyone_ranked_below_them`: predicate restatements
- `test_the_edit_ladder_is_the_review_ladder_and_not_a_second_reading_of_it`: predicate restatements
- `test_the_craft_and_workshop_predicates_read_rank_alone`: predicate restatements
- `test_the_content_admin_set_names_the_three_admin_tiers`: predicate restatements
- `test_every_content_admin_deletes`: allowed paths
- `test_the_forms_author_deletes_from_it`: allowed paths
- `test_a_content_admin_deletes_from_somebody_elses_form`: allowed paths
- `test_the_forms_author_edits_it`: allowed paths
- `test_a_content_admin_edits_somebody_elses_form`: allowed paths
- `test_the_author_edits_their_own_comment`: allowed paths

`test_privacy_withholding.py`

- `test_dedupe_still_reuses_a_machine_transcript`: allowed reuse path

`test_process_step_authorization.py`

- `test_a_stranger_may_still_fill_an_empty_field_while_resending_the_step_list_untouched`: allowed paths
- `test_a_stranger_may_append_a_step_because_a_step_that_does_not_exist_is_an_empty_field`: allowed paths
- `test_the_owner_may_still_delete_their_own_steps`: allowed paths
- `test_an_admin_may_still_rewrite_anybody_s_steps`: allowed paths

`test_record_edit_access.py`

- `test_an_untouched_artisan_save_by_a_contributor_is_not_refused`: no-op paths
- `test_a_status_the_contributor_cannot_set_is_left_to_the_status_policy`: no-op paths
- `test_attaching_photos_with_their_exif_needs_no_change_to_a_filled_field`: covered by test 7
- `test_the_owner_changes_a_filled_field`: allowed paths
- `test_an_admin_changes_a_filled_field`: allowed paths
- `test_a_data_access_edit_grant_changes_a_filled_field`: allowed paths
- `test_a_repost_of_the_same_location_is_not_a_change`: location repost no-ops
- `test_a_reposted_location_keeps_the_stored_one`: location repost no-ops
- `test_a_workshop_response_names_the_viewers_edit_level`: response field display
- `test_a_craft_response_names_the_viewers_edit_level`: response field display

`test_review_edit_authority.py`

- `test_the_same_reviewer_keeps_every_action_that_is_not_a_rewrite`: allowed path
- `test_a_professor_fixes_a_researchers_record_and_leaves_the_audit_trail`: allowed path with audit detail

`test_task_authority.py`

- `test_an_admin_may_assign_a_task_to_themselves`: allowed paths
- `test_an_admin_may_put_themselves_into_a_batch_alongside_the_people_they_assigned`: allowed paths
- `test_an_admin_may_mark_another_persons_task_done`: allowed paths
- `test_an_admin_may_reopen_a_task_they_marked_done_and_the_completion_stamp_is_cleared`: allowed paths
- `test_an_unknown_assignee_is_still_a_404_and_not_a_tier_refusal`: 404 detail
- `test_marking_a_quota_task_done_fills_the_reported_figure_to_the_target`: quota figure bookkeeping
- `test_reopening_does_not_put_the_reported_figure_back`: quota figure bookkeeping
- `test_an_override_leaves_no_trace_of_who_performed_it`: audit trace detail

### Kept

- `test_access_roster_admin.py`: KEEP 1: the queue is admin only; requests cannot be re-queued; the master admin row stays; no admits above your tier; KEEP 1: approving admits and deleting closes the door; KEEP 2: delete suspends and keeps the record; duplicates are refused; 8 of 16 tests kept
- `test_access_roster_gate.py`: KEEP 1: pending refusals leak nothing; only active rows admit; pending rows store the address only; KEEP 1: the master admin is never locked out; KEEP 1: unknown Google addresses get nothing; stale tiers never demote; the wrapper is gated; KEEP 1: wrong passwords, hammering, rejected retries and the ceiling write nothing new; 12 of 21 tests kept
- `test_access_roster_grandfathering.py`: KEEP 2: the migration admits every existing account at its own tier, once, idempotently; 4 of 7 tests kept
- `test_content_admin_parity.py`: KEEP 1: the content admin set is the three admin tiers and is_admin is not widened; 1 of 4 tests kept
- `test_identity_masking.py`: KEEP 1: no surface prints a full identity number; KEEP 2: masked numbers never overwrite real ones and real ones still save; 5 of 10 tests kept
- `test_permission_matrix.py`: KEEP 1: who may create, update and open records, crafts and workshops; KEEP 1: admins create, update and delete; KEEP 1: questionnaire building, defaults and workbook routes; KEEP 1: the edit ladder; KEEP 1: deletes, form edits, reuploads and comments; 19 of 41 tests kept
- `test_privacy_withholding.py`: KEEP 1: isolated audio, history and dedupe respect withholding; KEEP 1: identity lookups stop after a day of misses; 5 of 6 tests kept
- `test_process_step_authorization.py`: KEEP 1: a stranger cannot empty, delete or rename steps; KEEP 2: a refusal leaves nothing half saved; 4 of 8 tests kept
- `test_record_edit_access.py`: KEEP 1: contributors fill blanks and add, never change, clear or remove; KEEP 6: the production save that was wrongly refused; KEEP 2: photo EXIF lists and appended notes keep what is stored; KEEP 1: workshop edit access changes a filled field and is recorded; 14 of 24 tests kept
- `test_review_edit_authority.py`: KEEP 1: only those who may edit others' work rewrite from review, never a peer or a masked number; 4 of 6 tests kept
- `test_task_authority.py`: KEEP 1: task creation, assignment and completion stay within authority; 6 of 14 tests kept

## Platform: rate limits, proxies, idempotency, bounds, exports, request contract

35 files and 241 tests before; 27 files and 96 tests after.

### Deleted files

- `test_android_version_follows_publish.py`: release numbering read from files, no runtime behaviour (2 tests)
- `test_craft_picker_path.py`: category path display (1 tests)
- `test_import_footprint.py`: start-up import footprint, performance (7 tests)
- `test_insights_lane.py`: translation queue scheduling, retried on its own (6 tests)
- `test_interpreter_pin.py`: source-text checks of deploy scripts (6 tests)
- `test_nginx_response_times.py`: source-text checks of the deploy script (2 tests)
- `test_s3_client_reuse.py`: client reuse, performance (3 tests)
- `test_usage_log.py`: request timing telemetry (3 tests)

### Deleted tests

`test_android_location_compat.py`

- `test_the_web_shape_is_unaffected`: web shape unchanged, covered across the suite
- `test_lift_leaves_the_metadata_in_place`: lift helper internals
- `test_an_explicit_column_beats_the_metadata`: lift helper internals
- `test_lift_is_a_no_op_without_metadata`: lift helper internals

`test_app_release_version_code.py`

- `test_the_name_no_longer_derives_a_code`: removed derivation
- `test_the_download_name_carries_the_reset_version`: download file name

`test_app_url_guard.py`

- `test_production_boots_on_a_public_https_app_url`: boot happy paths and wiring
- `test_development_keeps_the_localhost_default`: boot happy paths and wiring
- `test_create_app_runs_the_guard`: boot happy paths and wiring
- `test_the_release_pins_production_and_a_public_app_url`: source-text check of the release

`test_app_version_cardinality.py`

- `test_an_implausible_version_code_is_not_recorded`: variants of the same bound
- `test_detached_writes_are_capped_when_the_database_is_slow`: variants of the same bound

`test_code_scanning_hardening.py`

- `test_good_proxy_entries_log_nothing`: no-op path
- `test_two_factor_logs_read_only_the_user_id`: log line field choice
- `test_transcript_docx_text_drops_control_characters`: same sanitising as test 4 for documents

`test_cross_portal_shared_modules.py`

- `test_the_shared_module_names_no_portal_specific_module`: import hygiene

`test_csv_formula_neutralisation.py`

- `test_the_cell_rule`: cell helper covered by the export tests

`test_export_text_encoding.py`

- `test_the_dataset_manifest_names_its_charset_and_sends_bengali_as_itself`: manifest charset detail

`test_forwarded_client_trust.py`

- `test_a_garbage_entry_stops_the_walk_at_the_last_address_a_proxy_wrote`: chain-walk variants
- `test_a_short_chain_is_the_address_our_proxy_saw`: chain-walk variants
- `test_a_trusted_inner_hop_is_walked_past_without_the_origin_secret`: chain-walk variants

`test_idempotency_key.py`

- `test_without_the_header_every_post_runs_as_before`: no-header path
- `test_a_slow_first_request_is_not_overtaken_before_15_minutes`: timing and allow-list constants
- `test_routes_outside_the_create_list_are_never_stored`: timing and allow-list constants
- `test_malformed_keys_and_anonymous_callers`: malformed key variants

`test_idempotency_revoked_replay.py`

- `test_a_live_session_still_gets_the_stored_answer`: allowed path

`test_naming.py`

- `test_the_golden_table_holds_the_design_rows`: meta checks on the table
- `test_the_table_is_present_and_not_empty`: meta checks on the table
- `test_transliteration_rows`: further golden subsets
- `test_plain_field_titles_match_the_golden_table`: further golden subsets
- `test_fields_places_sequences_leaves_and_collisions_match_the_golden_table`: further golden subsets
- `test_recording_sequences_read_the_question_after_its_own_section_code`: further golden subsets
- `test_workshop_file_names_match_the_golden_table`: further golden subsets
- `test_collisions_get_a_stable_suffix`: rules already pinned by golden rows
- `test_an_estimated_time_is_left_out_and_never_invented`: rules already pinned by golden rows
- `test_unknown_fields_are_left_out`: rules already pinned by golden rows
- `test_150_character_file_limit_cuts_subject_then_craft_then_place_but_never_the_tail`: rules already pinned by golden rows
- `test_windows_reserved_stems_and_empty_names_are_guarded`: rules already pinned by golden rows
- `test_content_disposition_carries_ascii_and_utf8_names`: same header rule as test 23
- `test_the_portal_word_is_this_repositorys`: portal word, date zone and capture time details
- `test_exports_are_dated_in_ist_and_templates_are_not`: portal word, date zone and capture time details
- `test_an_estimated_capture_time_is_left_out`: portal word, date zone and capture time details

`test_provider_secret_hygiene.py`

- `test_gemini_authenticates_with_the_header_google_documents`: header choice
- `test_a_failed_measurement_tells_the_researcher_what_to_do_and_nothing_else`: failure wording
- `test_a_failed_transcription_names_the_fault_not_the_providers_words`: failure wording
- `test_a_refused_gemini_key_reports_the_status_without_the_body`: failure wording
- `test_a_failed_refinement_leaves_the_transcript_and_says_so`: failure wording
- `test_an_unanticipated_job_failure_stores_a_plain_sentence_and_logs_the_rest`: failure wording
- `test_redact_secrets_leaves_ordinary_text_alone`: no-op path

`test_query_counts_db.py`

- `test_a_sessions_recordings_cost_the_same_reads_however_many_there_are`: statement counts, performance
- `test_an_artisans_record_reads_every_session_at_once`: statement counts, performance
- `test_the_corpus_feed_reads_primaries_and_consent_once_for_everyone`: statement counts, performance
- `test_saving_answers_reads_once_for_the_batch_and_writes_per_item`: statement counts, performance
- `test_old_build_responses_read_their_questions_and_answers_once`: statement counts, performance
- `test_proposals_write_every_draft_and_read_existing_answers_once`: statement counts, performance
- `test_a_peer_match_logs_every_match_in_one_write`: statement counts, performance
- `test_an_idle_worker_tick_is_one_read`: statement counts, performance
- `test_the_idle_tick_probe_says_true_for_due_stale_and_retried_work`: statement counts, performance
- `test_a_workshop_access_request_reads_the_admins_once`: statement counts, performance
- `test_a_task_batch_checks_and_writes_its_assignees_in_one_go`: statement counts, performance
- `test_a_task_batch_pages_every_member_exactly_once`: statement counts, performance

`test_rate_limit_identity_trust.py`

- `test_the_credential_bucket_uses_the_hop_counted_address`: same rule as test 1

`test_release_fingerprint.py`

- `test_line_endings_caches_and_runtime_files_do_not_change_it`: stability variant

`test_release_workflow_policy.py`

- `test_backend_deploy_runs_only_from_main_behind_checks_and_a_protected_environment`: source-text checks of workflow triggers
- `test_backend_deploy_pins_the_host_key_from_a_secret`: source-text checks of workflow triggers
- `test_android_publish_runs_only_for_main_commits_in_a_protected_environment`: source-text checks of workflow triggers
- `test_release_gate_credentials_only_reach_main`: source-text checks of workflow triggers
- `test_frontend_deploy_dispatch_is_bound_to_main`: source-text checks of workflow triggers
- `test_recover_backend_is_bound_to_main_and_the_backend_environment`: source-text checks of workflow triggers

`test_request_validation_errors.py`

- `test_a_blank_string_in_a_nullable_non_text_field_becomes_none`: normaliser internals
- `test_an_any_field_keeps_its_blank_string`: normaliser internals
- `test_a_nested_model_is_normalised_by_its_own_validator`: normaliser internals
- `test_a_whitespace_required_toolkit_name_fails_like_an_empty_one`: normaliser internals
- `test_a_plain_blank_text_model_keeps_its_own_config`: normaliser internals
- `test_non_dict_input_passes_through_untouched`: normaliser internals
- `test_a_plain_basemodel_is_not_normalised`: normaliser internals
- `test_a_single_craft_id_and_artisan_id_are_enough_for_the_names`: name derivation variants
- `test_typed_names_are_kept_as_sent`: name derivation variants
- `test_an_artisan_without_a_craft_gets_the_human_message`: name derivation variants
- `test_place_falls_back_to_the_artisan_location`: name derivation variants
- `test_only_the_requested_columns_are_derived`: name derivation variants
- `test_an_interview_place_comes_from_its_first_artisan_and_is_optional`: name derivation variants
- `test_labels_are_humanised_field_names`: error wording and labels
- `test_each_error_type_reads_as_a_sentence`: error wording and labels
- `test_the_body_drops_input_ctx_and_url_and_joins_unique_messages`: error wording and labels
- `test_a_validation_error_raised_inside_a_route_goes_through_the_same_handler`: error wording and labels
- `test_old_clients_joining_msg_now_read_sentences`: error wording and labels

`test_requestable_contract.py`

- `test_every_web_reader_decodes_the_route_through_the_one_parser`: source-text checks of the web parser
- `test_the_parser_names_the_same_two_keys_the_server_sends`: source-text checks of the web parser

`test_s3_checksum.py`

- `test_a_mismatched_checksum_put_is_rejected_by_s3`: S3 behaviour

`test_secret_verdicts.py`

- `test_the_fingerprint_is_stable_for_one_value_and_distinct_between_values`: verdict bookkeeping and display
- `test_a_passing_verdict_on_an_environment_key_outlives_the_process`: verdict bookkeeping and display
- `test_a_failing_verdict_persists_with_its_reason`: verdict bookkeeping and display
- `test_the_listing_shows_the_stored_verdict_for_an_environment_key`: verdict bookkeeping and display
- `test_removing_the_environment_key_leaves_nothing_verified`: verdict bookkeeping and display
- `test_putting_the_key_back_makes_the_old_verdict_true_again`: verdict bookkeeping and display
- `test_a_ui_entered_key_still_records_its_verdict_on_its_own_row`: verdict bookkeeping and display
- `test_saving_a_key_through_the_ui_resets_its_verdict_as_before`: verdict bookkeeping and display
- `test_an_override_hides_the_environment_verdict_and_deleting_it_gives_it_back`: verdict bookkeeping and display
- `test_a_persisted_verdict_leaves_the_engine_rankable_after_a_restart`: verdict bookkeeping and display
- `test_a_rotated_key_refreezes_the_engine_it_used_to_thaw`: verdict bookkeeping and display

`test_shared_parity.py`

- `test_every_string_key_is_unique_and_placeholders_are_named`: string key uniqueness

`test_web_proxy_viewer_address.py`

- `test_without_the_header_the_hop_count_still_decides`: variants
- `test_ipv6_viewers_are_normalised`: variants
- `test_forgot_password_budget_is_per_visitor_behind_the_proxy`: variants

`test_xlsx_report.py`

- `test_declared_parts_all_exist`: further package and formatting checks
- `test_every_relationship_resolves`: further package and formatting checks
- `test_openpyxl_can_read_it_back`: further package and formatting checks
- `test_the_equals_sign_the_researcher_typed_survives`: further package and formatting checks
- `test_no_rich_text_run_is_empty`: further package and formatting checks
- `test_overview_links_point_at_sheets_that_exist`: further package and formatting checks
- `test_transcript_renders_as_formatting_not_as_markdown`: further package and formatting checks
- `test_underscores_are_left_alone`: further package and formatting checks
- `test_prose_cells_are_wrapped_and_given_room`: further package and formatting checks
- `test_no_run_carries_an_empty_font`: further package and formatting checks

### Parametrize lists cut down

- `test_app_release_version_code.py::test_the_version_code_is_stored_as_sent`: 4 to 3 cases
- `test_request_validation_errors.py::test_an_underivable_name_is_a_readable_422_and_never_a_500`: 5 to 3 cases

### Kept

- `test_android_location_compat.py`: KEEP 3: an Android body with the district only in metadata still creates; none at all is refused; KEEP 2: lifted metadata reaches the columns exports read; 3 of 7 tests kept
- `test_app_release_version_code.py`: KEEP 2: the version code is stored as sent; 1 of 3 tests kept
- `test_app_url_guard.py`: KEEP 1: production refuses a local or plain-HTTP app URL; 1 of 5 tests kept
- `test_app_version_cardinality.py`: KEEP 1: caller-chosen version data cannot grow memory or rows without bound; 3 of 5 tests kept
- `test_bundle_import_body_bound.py`: KEEP 1: oversized bundle bodies are cut off or refused before reading; 2 of 2 tests kept
- `test_code_scanning_hardening.py`: KEEP 1: a bad proxy entry is never echoed into the log; KEEP 2: spreadsheet cells drop XML-illegal characters; 2 of 5 tests kept
- `test_cross_portal_shared_modules.py`: KEEP 3: the shared module matches the other portal; 1 of 2 tests kept
- `test_csv_formula_neutralisation.py`: KEEP 1: every CSV export neutralises formulas; 3 of 4 tests kept
- `test_export_text_encoding.py`: KEEP 2: CSV exports carry a byte-order mark so Indic text survives; 1 of 2 tests kept
- `test_forwarded_client_trust.py`: KEEP 1: only our proxies choose the client address; 7 of 10 tests kept
- `test_idempotency_body_bound.py`: KEEP 1: an oversized body is streamed, never buffered; 1 of 1 tests kept
- `test_idempotency_key.py`: KEEP 2: a repeat writes no duplicate; keys are per account and per body; failures are not remembered; KEEP 2: running, killed and stale requests are taken over exactly once; KEEP 2: the real app installs it and the store round-trips; KEEP 2: an outbox replay files one record; drifted bytes write nothing; 11 of 15 tests kept
- `test_idempotency_revoked_replay.py`: KEEP 1: revoked, deleted and scoped callers are never served a stored answer; 3 of 4 tests kept
- `test_naming.py`: KEEP 7: titles, recordings, exports and files match the golden naming table; KEEP 7: object keys and download names are ASCII with the UTF-8 name alongside; KEEP 3: the sibling portal carries the same table and implementation; 8 of 24 tests kept
- `test_provider_secret_hygiene.py`: KEEP 1: provider keys never reach URLs, stored columns or error text; 4 of 11 tests kept
- `test_query_counts_db.py`: KEEP 2: a stale batch read never misreports unchanged or conflict; KEEP 1: batched consent verdicts match one-at-a-time answers; 2 of 14 tests kept
- `test_rate_limit_identity_trust.py`: KEEP 1: forwarded prefixes and unverified bearers never buy a fresh bucket; 4 of 5 tests kept
- `test_release_fingerprint.py`: KEEP 5: code changes move the release fingerprint health reports; 2 of 3 tests kept
- `test_release_workflow_policy.py`: KEEP 1: no workflow trusts an unpinned SSH host key; KEEP 1: the pin script refuses without a key and writes a strict known_hosts; 3 of 9 tests kept
- `test_request_dto_contract.py`: KEEP 3: every request body a client sends validates against its route; 2 of 2 tests kept
- `test_request_validation_errors.py`: KEEP 3: blank optional strings are null, blank required ones fail, extra keys are refused; KEEP 3: the shipped Android tool body validates and a nameless tool is refused; KEEP 2: explicit clears, derived names never overwrite sent ones, and no 500s; KEEP 1: validation logs paths, never values; KEEP 3: a malformed JSON body is one readable sentence; 11 of 29 tests kept
- `test_requestable_contract.py`: KEEP 3: the envelope keys, the cap and paging to the last row; 3 of 5 tests kept
- `test_s3_checksum.py`: KEEP 2: the checksum is signed into the upload URL; 1 of 2 tests kept
- `test_secret_verdicts.py`: KEEP 1: stored verdicts hold no trace of a key and go stale when the key changes; 5 of 16 tests kept
- `test_shared_parity.py`: KEEP 3: shared files, generated outputs and the vocabulary match the manifest; 3 of 4 tests kept
- `test_web_proxy_viewer_address.py`: KEEP 1: the viewer address is believed only with the right secret; 3 of 6 tests kept
- `test_xlsx_report.py`: KEEP 2: exported workbooks are valid, never formulas, within Excel's limits; 6 of 16 tests kept

## AI features, providers, model downloads and allowances

12 files and 225 tests before; 12 files and 67 tests after.

### Deleted tests

`test_ai_features.py`

- `test_every_module_imports_without_the_optional_dependencies`: import hygiene
- `test_importing_the_package_does_not_pull_in_a_heavy_dependency`: import hygiene
- `test_public_surface_is_what_init_advertises`: import hygiene
- `test_master_switch_alone_enables_nothing`: flag parsing variants and documentation meta
- `test_capability_flag_alone_enables_nothing`: flag parsing variants and documentation meta
- `test_a_nonsense_flag_value_is_a_note_not_a_crash`: flag parsing variants and documentation meta
- `test_every_variable_the_code_reads_is_documented`: flag parsing variants and documentation meta
- `test_settings_survive_every_variable_being_set_at_once`: flag parsing variants and documentation meta
- `test_disabled_capability_raises_feature_disabled`: error classes and messages
- `test_disabled_beats_a_bad_image`: error classes and messages
- `test_a_disabled_call_is_catchable_as_the_base_error`: error classes and messages
- `test_enabled_without_the_local_package_raises_dependency_missing`: error classes and messages
- `test_vectorisation_without_vtracer_or_a_key_explains_both_options`: error classes and messages
- `test_enabled_hosted_provider_without_a_key_raises_not_configured`: error classes and messages
- `test_an_unknown_provider_id_lists_the_real_ones`: error classes and messages
- `test_an_explicit_provider_is_never_silently_swapped`: error classes and messages
- `test_a_provider_that_does_not_implement_the_capability_is_rejected`: error classes and messages
- `test_sniff_reads_png_and_jpeg_headers`: source loading helpers
- `test_load_source_accepts_bytes_and_paths`: source loading helpers
- `test_load_source_refuses_what_it_cannot_identify`: source loading helpers
- `test_a_missing_file_is_a_typed_error_not_an_oserror`: source loading helpers
- `test_probe_reports_dormant_on_a_default_installation`: probe display and cost declarations
- `test_probe_distinguishes_the_master_switch_from_the_capability_switch`: probe display and cost declarations
- `test_probe_names_the_missing_package_when_the_flags_are_on`: probe display and cost declarations
- `test_probe_is_json_safe`: probe display and cost declarations
- `test_every_provider_declares_its_resource_cost_and_how_it_was_established`: probe display and cost declarations
- `test_hosted_separation_declares_the_pillow_it_needs`: probe display and cost declarations
- `test_format_probe_is_readable_and_says_how_to_turn_it_on`: probe display and cost declarations
- `test_a_spent_deadline_refuses_to_start_more_work`: deadline and logging helpers
- `test_a_live_deadline_hands_out_what_is_left`: deadline and logging helpers
- `test_warn_once_says_it_once`: deadline and logging helpers
- `test_errors_serialise_for_a_future_route`: deadline and logging helpers

`test_ai_features_providers.py`

- `test_hosted_background_removal_returns_the_cutout`: adapter happy paths
- `test_hosted_vectorisation_flags_the_watermark`: adapter happy paths
- `test_production_mode_is_only_ever_chosen_deliberately`: adapter happy paths
- `test_out_of_credit_is_a_provider_failure_with_a_way_out`: provider error classification and wording
- `test_rate_limiting_carries_the_retry_hint`: provider error classification and wording
- `test_a_rejected_key_is_a_configuration_problem_not_a_failure`: provider error classification and wording
- `test_a_timeout_is_typed_and_suggests_the_queue`: provider error classification and wording
- `test_an_unreachable_host_never_escapes_as_a_requests_error`: provider error classification and wording
- `test_the_deadline_reaches_the_socket`: provider error classification and wording
- `test_vendor_error_bodies_are_summarised_whatever_shape_they_are`: provider error classification and wording
- `test_hosted_separation_without_pillow_says_so_before_spending_a_credit`: provider error classification and wording
- `test_background_removal_is_available_where_separation_is_not`: provider error classification and wording

`test_ai_provider_replies.py`

- `test_the_deployment_defaults_are_the_approved_current_models`: model defaults and request parameters
- `test_reasoning_openai_models_are_sent_no_temperature`: model defaults and request parameters
- `test_a_blocked_summary_is_declined_and_not_retried`: retry detail
- `test_measurement_moves_to_the_fallback_model_when_the_first_is_missing`: fallback variants of test 7
- `test_refinement_runs_on_gemini_even_where_an_openai_key_exists`: fallback variants of test 7

`test_answer_drafts.py`

- `test_parse_answers_keeps_only_asked_non_empty_answers`: parser and prompt details
- `test_the_prompt_numbers_questions_and_forbids_inference`: parser and prompt details
- `test_a_persons_edit_keeps_the_machine_provenance`: provenance and section bookkeeping
- `test_the_ordinary_save_path_applies_the_origin_rule`: provenance and section bookkeeping
- `test_accept_labels_kept_and_edited_answers_and_skips_empty`: provenance and section bookkeeping
- `test_dismiss_marks_the_sections_pending_drafts`: provenance and section bookkeeping
- `test_accept_refuses_a_question_outside_the_section`: provenance and section bookkeeping
- `test_the_flag_defaults_to_off`: flag default, covered by test 6
- `test_exports_mark_a_machine_suggested_answer`: export origin markers
- `test_the_text_export_and_the_answer_sheet_carry_the_origin`: export origin markers
- `test_the_consolidated_csv_carries_the_origin_in_its_last_column`: export origin markers
- `test_a_merge_fill_keeps_the_answers_origin`: export origin markers
- `test_pasted_text_in_an_interview_with_no_participant_is_drafted_by_default`: allowed default

`test_model_artifact_download.py`

- `test_the_two_trace_models_are_pinned_to_the_published_exports`: pin table meta checks
- `test_the_web_runtime_binaries_are_listed_as_one_artifact_beside_the_models`: pin table meta checks
- `test_an_image_row_that_is_incomplete_cannot_be_published`: pin table meta checks
- `test_the_switch_is_a_setting_that_defaults_to_on_and_blank_store_means_unset`: settings plumbing
- `test_the_environment_can_turn_the_switch_off`: settings plumbing
- `test_while_dark_the_listing_has_no_image_model`: listing display
- `test_switched_on_the_image_model_is_listed_with_its_gates`: listing display
- `test_every_signed_in_account_may_download_an_image_model`: allowed path
- `test_a_head_reports_length_and_digest_without_the_body`: HEAD variant

`test_paid_ai_allowance.py`

- `test_the_refusal_says_when_to_try_again`: refusal wording
- `test_one_reader_spending_their_allowance_leaves_another_reader_able_to_ask`: not-charged paths
- `test_a_question_refused_before_any_spend_is_not_counted`: not-charged paths
- `test_measurement_has_a_portal_wide_ceiling`: same ceiling rule as test 4

`test_provision_model_artifacts.py`

- `test_the_plan_is_every_pinned_image_file_except_the_withheld_denoiser`: plan details
- `test_the_store_root_follows_the_api_and_a_missing_one_is_pinned`: plan details
- `test_a_second_run_skips_every_file_whose_digest_matches`: skip and refetch variants
- `test_a_file_with_the_right_length_and_the_wrong_bytes_is_fetched_again`: skip and refetch variants
- `test_a_wanted_file_without_a_download_address_is_refused`: input validation of the download list
- `test_download_lines_must_name_a_model_key_and_an_https_address`: input validation of the download list
- `test_the_command_line_plans_then_installs_and_exits_1_on_a_mismatch`: command-line plumbing
- `test_the_release_deploy_turns_the_models_on_and_provisions_their_files_before_the_switch`: source-text check of the release deploy

`test_stt_providers.py`

- `test_the_craft_vocabulary_loads_from_its_data_file`: vocabulary loading
- `test_every_term_fits_what_a_provider_will_accept`: vocabulary loading
- `test_deepgram_gets_no_more_terms_than_its_ceilings_allow`: vocabulary loading
- `test_a_missing_vocabulary_file_costs_the_boost_and_nothing_else`: vocabulary loading
- `test_deepgram_asks_nova_3_for_multilingual_diarized_boosted_audio`: request parameters and model choice
- `test_deepgram_never_sends_both_diarize_forms`: request parameters and model choice
- `test_a_deepgram_model_override_is_honoured`: request parameters and model choice
- `test_elevenlabs_asks_scribe_v3_to_diarize_and_bias_towards_the_craft`: request parameters and model choice
- `test_scribe_v3_is_the_default_when_nothing_is_configured`: request parameters and model choice
- `test_an_explicit_elevenlabs_model_wins_over_the_upgrade`: request parameters and model choice
- `test_deepgram_paragraphs_become_labelled_speaker_turns`: speaker label formatting
- `test_deepgram_words_carry_the_speakers_when_paragraphs_do_not`: speaker label formatting
- `test_one_voice_is_not_decorated_with_a_label_that_says_nothing`: speaker label formatting
- `test_a_response_without_any_diarization_still_transcribes`: speaker label formatting
- `test_an_empty_deepgram_response_is_empty_not_broken`: speaker label formatting
- `test_elevenlabs_speaker_ids_become_the_same_labels_deepgram_produces`: speaker label formatting
- `test_a_solo_elevenlabs_recording_keeps_its_plain_transcript`: speaker label formatting
- `test_the_speaker_label_is_the_shape_the_exporter_recognises`: speaker label formatting
- `test_deepgram_retries_once_without_the_options_it_was_refused`: retry variant of test 19
- `test_the_admin_ranking_decides_who_is_asked_first`: ranking and wording
- `test_a_bad_key_everywhere_names_the_provider_rather_than_the_status`: ranking and wording

`test_transcript_insights.py`

- `test_the_master_switch_alone_is_not_enough_and_neither_is_the_capability_switch`: flag and probe details
- `test_the_probe_covers_every_capability_including_insights`: flag and probe details
- `test_a_bad_max_characters_value_falls_back_to_the_default_with_a_note`: flag and probe details
- `test_select_sources_across_the_three_transcription_modes_and_an_edit`: prompt, parsing and translation helpers
- `test_source_hash_is_stable_and_sensitive`: prompt, parsing and translation helpers
- `test_more_than_five_lines_is_trimmed_and_fenced_json_is_accepted`: prompt, parsing and translation helpers
- `test_quotes_may_come_from_the_original_language_source`: prompt, parsing and translation helpers
- `test_malformed_output_gives_an_empty_result_and_does_not_raise`: prompt, parsing and translation helpers
- `test_chunking_respects_paragraph_bounds`: prompt, parsing and translation helpers
- `test_translation_past_the_cap_is_partial`: prompt, parsing and translation helpers
- `test_english_input_is_not_needed_and_makes_no_second_call`: prompt, parsing and translation helpers
- `test_a_failed_chunk_fails_the_translation_and_the_summary_is_still_stored`: prompt, parsing and translation helpers
- `test_a_non_english_transcript_is_translated`: prompt, parsing and translation helpers
- `test_with_the_feature_off_nothing_is_queued_and_queued_jobs_are_not_drained`: queue mechanics
- `test_an_insights_job_never_fetches_from_s3`: queue mechanics
- `test_a_provider_429_retries_with_backoff`: queue mechanics
- `test_with_no_key_the_job_is_unavailable`: queue mechanics
- `test_an_empty_transcript_completes_the_job_as_empty`: queue mechanics
- `test_regenerate_adds_a_version_supersedes_the_old_and_freezes_generated`: queue mechanics
- `test_get_returns_the_contract_shape`: response shapes and status codes
- `test_states_queued_failed_no_transcript_and_not_generated`: response shapes and status codes
- `test_patch_limits`: response shapes and status codes
- `test_patch_without_a_current_row_is_404`: response shapes and status codes
- `test_regenerate_with_no_transcript_is_422`: response shapes and status codes
- `test_the_batch_caps_at_50_and_leaves_out_unknown_ids`: batch and routing details
- `test_the_batch_route_is_not_swallowed_by_the_media_id_route`: batch and routing details
- `test_a_dry_run_writes_nothing`: backfill script
- `test_execute_with_the_feature_off_exits_2`: backfill script
- `test_execute_queues_only_eligible_media_at_priority_90_and_is_idempotent`: backfill script
- `test_regenerate_on_an_edited_summary_claims_the_active_automatic_job`: claim variants
- `test_regenerate_while_a_requested_job_is_active_queues_nothing_more`: claim variants
- `test_regenerate_on_an_unedited_summary_leaves_an_active_automatic_job_alone`: claim variants
- `test_a_declined_summary_is_not_retried`: retry and wording details
- `test_an_anthropic_refusal_is_a_failure_that_does_not_retry`: retry and wording details
- `test_a_busy_failing_or_unreachable_provider_retries`: retry and wording details
- `test_the_failed_translation_note_names_no_action_a_reader_may_not_have`: retry and wording details
- `test_the_translation_instruction_matches_designer_portal`: retry and wording details
- `test_a_provider_out_of_credit_holds_the_job_instead_of_closing_it`: retry and wording details

`test_transcript_insights_db.py`

- `test_the_drain_filter_on_the_job_type_is_valid_sql`: SQL validity covered by test 3

`test_user_ai_keys.py`

- `test_a_designer_with_no_key_of_their_own_runs_on_the_deployments`: key and model selection variants
- `test_nothing_configured_anywhere_resolves_to_nothing`: key and model selection variants
- `test_a_claude_key_does_not_capture_transcription`: key and model selection variants
- `test_a_designer_holding_two_keys_gets_the_one_that_can_do_the_job`: key and model selection variants
- `test_a_picked_model_is_a_preference_and_not_a_restriction`: key and model selection variants
- `test_the_deployments_openai_key_can_still_transcribe`: key and model selection variants
- `test_a_model_the_catalogue_no_longer_knows_falls_back_within_the_same_key`: key and model selection variants
- `test_a_key_with_no_model_chosen_runs_the_providers_default`: key and model selection variants
- `test_no_claude_model_claims_it_can_transcribe`: catalogue meta checks
- `test_every_provider_offers_at_least_one_model_for_every_task_it_claims`: catalogue meta checks
- `test_every_providers_default_model_is_in_its_own_list_and_can_do_the_text_verbs`: catalogue meta checks
- `test_the_shape_check_catches_the_wrong_providers_key_and_admits_the_right_one`: catalogue meta checks
- `test_every_managed_provider_key_the_catalogue_names_actually_exists_in_the_settings_hub`: catalogue meta checks
- `test_the_deployments_text_verbs_run_on_gemini_and_never_fall_to_openai`: catalogue meta checks
- `test_an_operator_who_selects_openai_gets_the_cost_parity_model`: catalogue meta checks

### Parametrize lists cut down

- `test_transcript_insights.py::test_a_refused_key_or_request_closes_the_job_without_retrying`: 4 to 3 cases

### Kept

- `test_ai_features.py`: KEEP 1: the optional AI features stay off unless both switches are set; KEEP 1: byte and pixel ceilings hold; KEEP 1: the probe never leaks a secret; 4 of 36 tests kept
- `test_ai_features_providers.py`: KEEP 1: a non-image or endless provider reply is refused; 2 of 14 tests kept
- `test_ai_provider_replies.py`: KEEP 5: provider refusals are declines and empty replies are empty; KEEP 5: a missing model falls back; KEEP 1: version, cost and badges follow the admin rule; 4 of 9 tests kept
- `test_answer_drafts.py`: KEEP 1: every draft route is off while the flag is off; KEEP 2: drafting writes no answer, never overwrites a typed one, and a half-failed accept writes nothing; KEEP 1: strangers and non-editors are refused; KEEP 1: withdrawn consent stops every draft; 9 of 22 tests kept
- `test_model_artifact_download.py`: KEEP 1: a dark image model answers exactly like an unknown id; KEEP 5: a download resumes at the right offset; KEEP 1: mismatched bytes, outside paths and anonymous callers are refused; 5 of 14 tests kept
- `test_paid_ai_allowance.py`: KEEP 1: the hourly and portal-wide allowances hold, including for drafting; KEEP 1: measurement has its own allowance and queued work waits; KEEP 6: the shared allowance survives restarts and is spent once; 8 of 12 tests kept
- `test_paid_ai_allowance_db.py`: KEEP 6: the counters live in the database and survive a restart; 1 of 1 tests kept
- `test_provision_model_artifacts.py`: KEEP 2: model files are verified before they go live and a bad file stops the run; 4 of 12 tests kept
- `test_stt_providers.py`: KEEP 5: a refused model falls back once and a second refusal fails; KEEP 5: rejected keys, throttling and outages move or defer the job and always terminate; 6 of 27 tests kept
- `test_transcript_insights.py`: KEEP 1: insights are off by default, every route is off with the flag, and anonymous callers are refused first; KEEP 2: only verbatim quotes survive; KEEP 2: one job per transcription, and edited insights are never replaced silently; KEEP 1: only the uploader or an admin edits; KEEP 2: the server stamps edits and refuses stale versions; KEEP 1: a refused key closes the job without retrying; KEEP 1: withdrawn consent sends nothing; 14 of 52 tests kept
- `test_transcript_insights_db.py`: KEEP 2: versions are unique, deletes cascade, jobs run and are claimed once; KEEP 1: withdrawn consent queues nothing through the real ledger; 5 of 6 tests kept
- `test_user_ai_keys.py`: KEEP 5: a designer's own key is used; KEEP 1: a personal key is never used for anyone else's work; KEEP 5: a broken key or a database hiccup falls back to the deployment key; 5 of 20 tests kept

## Transcription, consent, dictation and subtitles

23 files and 256 tests before; 21 files and 99 tests after.

### Deleted files

- `test_consent_backfill.py`: one-off backfill script (1 tests)
- `test_transcript_translation_progress.py`: progress count display (1 tests)

### Deleted tests

`test_audio_isolation.py`

- `test_the_isolator_is_asked_with_the_key_in_a_header_and_answers_audio`: request shape
- `test_each_refusal_says_what_it_is_and_only_self_clearing_ones_hold`: refusal classification wording
- `test_the_cleaned_copy_keeps_the_file_name`: file name
- `test_a_video_or_an_already_cleaned_recording_is_left_alone`: skip variants

`test_consent_gate.py`

- `test_recording_upload_filing_and_approval_never_consult_the_gate`: allowed paths

`test_consent_ledger.py`

- `test_the_rule_never_answers_awaiting`: covered by test 1
- `test_the_verdict_reads_as_the_consent_words`: verdict wording
- `test_a_copied_row_is_copied_once`: copy bookkeeping
- `test_the_schema_declares_the_one_store_exactly`: schema declaration meta

`test_inline_transcribe_consent.py`

- `test_an_admin_still_can`: allowed path
- `test_refining_waits_while_no_consent_is_recorded`: waiting variant

`test_media_transcribe_choice.py`

- `test_the_sound_is_taken_out_of_a_video_with_the_picture_dropped`: audio extraction details
- `test_a_video_without_sound_leaves_no_file_behind`: audio extraction details
- `test_real_ffmpeg_extracts_the_sound_of_a_real_video`: audio extraction details
- `test_a_video_reaches_the_provider_as_its_sound_only`: audio extraction details
- `test_audio_is_sent_as_it_was_recorded`: audio extraction details
- `test_the_box_and_the_admin_switches_decide_together`: switch combinations
- `test_an_auto_switch_queues_a_file_whose_box_was_left_off`: switch combinations
- `test_an_image_upload_is_left_alone`: switch combinations
- `test_the_admin_switches_ship_off_and_save_what_was_asked`: settings defaults and estimate arithmetic
- `test_the_backfill_switch_needs_the_estimate_confirmed`: settings defaults and estimate arithmetic
- `test_the_estimate_counts_hours_and_cost`: settings defaults and estimate arithmetic

`test_odia_script.py`

- `test_every_mapped_code_point_is_an_assigned_odia_character`: mapping table internals
- `test_the_parallel_blocks_map_by_offset`: mapping table internals
- `test_other_scripts_and_punctuation_stay`: mapping table internals
- `test_positions_follow_length_changes`: mapping table internals
- `test_odia_codes`: mapping table internals
- `test_other_codes`: mapping table internals

`test_odia_script_backfill_db.py`

- `test_the_script_imports_no_service_or_transcription_module`: import hygiene

`test_odia_store.py`

- `test_the_odia_hint_or_detection_converts`: hint variant

`test_search_embedding_consent.py`

- `test_consent_given_later_is_picked_up_by_itself`: allowed path and variant
- `test_a_withdrawn_participant_consent_stops_the_next_embedding_of_an_interview`: allowed path and variant

`test_transcribe_only.py`

- `test_translation_is_on_only_for_transcribe_and_translate`: mode plumbing and allowed paths
- `test_saving_the_choice_writes_the_existing_mode_column`: mode plumbing and allowed paths
- `test_an_automatic_translation_still_queues_while_translate_is_on`: mode plumbing and allowed paths
- `test_a_person_asked_summary_still_runs_while_transcribe_only`: mode plumbing and allowed paths
- `test_an_automatic_translation_runs_as_before_while_translate_is_on`: mode plumbing and allowed paths
- `test_an_unrelated_switch_leaves_the_choice_alone`: mode plumbing and allowed paths
- `test_a_video_is_sized_at_a_video_rate_not_an_audio_one`: estimate arithmetic
- `test_a_stored_duration_beats_any_size_guess`: estimate arithmetic
- `test_the_candidates_query_reads_every_stored_duration_and_the_media_type`: estimate arithmetic
- `test_the_estimate_leaves_out_translation_while_transcribe_only`: estimate arithmetic
- `test_collect_marks_candidates_by_the_switch`: estimate arithmetic
- `test_the_retranscribe_estimate_follows_the_switch`: estimate arithmetic
- `test_the_sweep_says_transcribe_only_instead_of_queueing`: estimate arithmetic
- `test_a_turn_without_english_reads_not_translated_never_translating`: notice display and variant of test 8
- `test_the_neutral_notice_shows_only_while_english_is_missing`: notice display and variant of test 8
- `test_turns_read_not_translated_whenever_no_translation_is_coming`: notice display and variant of test 8
- `test_the_general_settings_route_audits_a_mode_change_and_stops_queued_translations`: notice display and variant of test 8

`test_transcript_contract.py`

- `test_the_examples_carry_every_field_their_type_names`: example field checks
- `test_timestamps`: example field checks
- `test_lengths`: example field checks
- `test_the_example_offsets_point_at_their_words`: example field checks
- `test_the_copy_fixtures_byte_for_byte`: copy fixtures and wording
- `test_the_subtitle_fixtures_byte_for_byte`: copy fixtures and wording
- `test_the_strings_are_complete_sentences_with_no_gap_admissions`: copy fixtures and wording
- `test_the_pasted_english_fixtures_byte_for_byte`: copy fixtures and wording
- `test_the_declined_notice_for_others_names_no_provider`: copy fixtures and wording
- `test_speaker_colours`: colours
- `test_the_palette_has_a_light_and_dark_colour_for_every_key`: colours
- `test_the_example_colour_keys_follow_the_rule`: colours
- `test_the_preview_fixtures`: preview fixtures
- `test_a_legacy_preview_has_no_transcript_prefix_or_markdown`: preview fixtures

`test_transcript_db.py`

- `test_a_transcript_made_before_the_pipeline_gets_its_turns_on_first_read`: translation queue and display variants
- `test_the_routes_answer_the_contract_shapes`: translation queue and display variants
- `test_opening_or_exporting_an_old_transcript_queues_its_translation_once`: translation queue and display variants
- `test_a_declined_translation_is_marked_and_the_running_job_queues_no_second_one`: translation queue and display variants
- `test_declined_english_shows_by_role_and_a_person_adds_it_whole_or_per_turn`: translation queue and display variants
- `test_a_recording_declined_before_the_marker_reads_declined_from_its_job`: translation queue and display variants
- `test_no_speech_reads_finished_and_a_failed_job_outranks_a_stale_queued`: translation queue and display variants
- `test_the_sweep_counts_then_queues_once_and_prints_no_words`: translation queue and display variants
- `test_transcribe_only_reads_ready_queues_nothing_and_people_still_add_english`: translation queue and display variants
- `test_an_old_transcript_under_transcribe_only_queues_nothing_and_turning_it_back_on_is_not_retroactive`: translation queue and display variants
- `test_the_settings_route_switches_transcribe_only_and_stands_down_queued_automatic_translations`: translation queue and display variants

`test_transcript_export.py`

- `test_turn_rows_have_speaker_times_and_english`: row fields, filters and names
- `test_filters_parse_and_narrow`: row fields, filters and names
- `test_the_bundle_names_follow_the_naming_grammar`: row fields, filters and names
- `test_a_recording_row_carries_english_a_person_pasted_whole`: row fields, filters and names

`test_transcript_export_db.py`

- `test_a_batch_costs_the_same_reads_for_two_recordings_or_ten`: read counts, performance

`test_transcript_pipeline.py`

- `test_scribe_is_billed_at_the_pay_as_you_go_rate_and_keeps_its_words`: provider request and parsing details
- `test_the_adapter_asks_for_scribe_v3_with_the_recordings_key_terms`: provider request and parsing details
- `test_a_scribe_v3_reply_keeps_its_words_speakers_timings_and_language`: provider request and parsing details
- `test_the_badge_names_the_model_that_made_each_version`: provider request and parsing details
- `test_scribe_words_become_speaker_turns_with_timings_offsets_and_unsure_spans`: provider request and parsing details
- `test_a_long_monologue_splits_only_at_a_pause`: provider request and parsing details
- `test_turns_without_words_come_from_segments_or_paragraphs`: provider request and parsing details
- `test_language_codes_read_as_the_portals_short_codes`: provider request and parsing details
- `test_key_terms_put_the_most_specific_first_and_stop_at_one_thousand`: provider request and parsing details
- `test_scribe_v3_is_sent_up_to_one_thousand_key_terms`: provider request and parsing details
- `test_one_pass_translates_turn_by_turn_keyed_by_id_and_keeps_english_as_it_is`: translation helpers
- `test_a_turn_left_out_is_asked_for_again_once_on_its_own`: translation helpers
- `test_speech_the_model_marks_unclear_is_translated_not_failed`: translation helpers
- `test_a_partly_unclear_turn_is_kept_and_a_bare_summary_still_is_not`: translation helpers
- `test_digits_from_any_script_are_read_as_ascii_numbers`: translation helpers
- `test_long_transcripts_split_on_turn_boundaries_and_gloss_a_term_once`: translation helpers
- `test_copies_quote_every_english_line_and_never_repeat_english`: copy and document formatting
- `test_subtitles_never_carry_a_cue_arrow_or_an_empty_cue`: copy and document formatting
- `test_the_docx_is_a_word_package_with_every_turn`: copy and document formatting
- `test_an_answer_that_cannot_point_at_the_transcript_says_it_is_not_covered`: display states and helpers
- `test_the_six_states`: display states and helpers
- `test_a_recording_with_no_speech_is_finished_and_asks_for_nothing`: display states and helpers
- `test_a_failed_job_outranks_a_stale_queued_on_the_recording`: display states and helpers
- `test_glossary_terms_are_only_what_was_heard_and_link_to_the_master_list`: display states and helpers
- `test_a_quote_card_clip_is_padded_and_clamped`: display states and helpers
- `test_the_backfill_estimate_drops_the_key_term_rate_without_a_vocabulary`: backfill, notice and pasted-English helpers
- `test_the_backfill_goes_oldest_first_inside_the_budget`: backfill, notice and pasted-English helpers
- `test_each_speaker_gets_a_few_seconds_of_their_longest_turn_to_be_heard_by`: backfill, notice and pasted-English helpers
- `test_ensure_version_queues_the_translation_only_when_it_makes_the_version`: backfill, notice and pasted-English helpers
- `test_declined_is_the_versions_marker_or_an_old_jobs_declined_sentence`: backfill, notice and pasted-English helpers
- `test_the_english_notice_by_role_and_when_it_goes_away`: backfill, notice and pasted-English helpers
- `test_pasted_english_splits_on_blank_lines`: backfill, notice and pasted-English helpers
- `test_a_declined_turn_never_reads_translating`: backfill, notice and pasted-English helpers
- `test_the_sweep_buckets_in_order`: backfill, notice and pasted-English helpers
- `test_the_pasted_english_follows_the_turns_in_every_copy_and_document`: backfill, notice and pasted-English helpers

`test_transcription_parity.py`

- `test_the_package_imports_no_portal_code`: import hygiene

`test_transcription_pause.py`

- `test_the_config_route_reports_the_pause`: status display

`test_transcription_service.py`

- `test_muse_sends_the_documented_request`: Muse adapter details
- `test_muse_one_voice_keeps_the_plain_transcript`: Muse adapter details
- `test_muse_errors_map_to_typed_failures`: Muse adapter details
- `test_muse_retries_a_500_once_then_fails`: Muse adapter details
- `test_muse_is_disabled_by_default_and_last_in_the_default_order`: Muse adapter details
- `test_deepgram_paragraph_segments_carry_timings`: segment formatting
- `test_elevenlabs_word_segments_group_by_voice`: segment formatting
- `test_a_cooling_provider_is_skipped_without_a_call`: cooldown, billing and part-size details
- `test_scribe_is_billed_for_key_terms_only_when_they_are_sent`: cooldown, billing and part-size details
- `test_a_spend_cap_buys_fewer_minutes_when_key_terms_are_sent`: cooldown, billing and part-size details
- `test_an_empty_answer_is_kept_but_the_next_provider_still_gets_a_turn`: cooldown, billing and part-size details
- `test_cooldown_honours_retry_after_doubles_caps_and_only_jitters_upwards`: cooldown, billing and part-size details
- `test_parts_cut_at_a_silence_inside_the_window_and_stay_under_ten_minutes`: cooldown, billing and part-size details
- `test_whisper_over_its_ceiling_goes_in_parts_and_under_it_whole`: cooldown, billing and part-size details
- `test_the_window_applies_once_unpaused_and_wraps_midnight`: window, cache key and outcome shape
- `test_same_bytes_same_options_share_one_cache_key`: window, cache key and outcome shape
- `test_outcome_dict_keeps_the_shape_clients_read`: window, cache key and outcome shape

`test_transcription_service_portal.py`

- `test_unpaused_and_inside_the_window_transcription_is_selected`: allowed paths, wording and ranking details
- `test_the_paused_answer_is_a_calm_unavailable`: allowed paths, wording and ranking details
- `test_muse_is_off_by_default_even_with_a_key`: allowed paths, wording and ranking details
- `test_an_older_client_may_save_a_ranking_without_muse`: allowed paths, wording and ranking details
- `test_the_catalogue_names_muse_for_both_clients`: allowed paths, wording and ranking details
- `test_a_job_throttled_three_times_by_one_provider_skips_it`: allowed paths, wording and ranking details
- `test_the_spoken_language_is_never_read_from_the_state_or_place`: allowed paths, wording and ranking details
- `test_no_answer_is_consent_assumed_by_default_and_is_sent`: covered by test_consent_ledger
- `test_the_merge_maps_each_old_row_to_one_ledger_row`: merge planning internals
- `test_the_merge_plans_only_uncopied_rows_and_reports_the_fallback_actor`: merge planning internals

`test_transcription_workdir.py`

- `test_the_directory_is_created_where_configured`: directory placement
- `test_the_default_lives_under_the_app_or_falls_back`: directory placement
- `test_the_worker_start_sweeps`: directory placement
- `test_parts_are_cut_in_the_working_directory`: directory placement
- `test_a_download_lands_in_the_working_directory`: directory placement
- `test_a_size_refused_by_head_creates_nothing`: cleanup variants
- `test_a_failed_transfer_removes_its_file`: cleanup variants
- `test_a_refusal_mid_stream_removes_its_file`: cleanup variants
- `test_an_interrupt_removes_its_file`: cleanup variants
- `test_a_close_that_fails_removes_its_file`: cleanup variants
- `test_a_cancelled_caller_leaves_nothing_behind`: cleanup variants
- `test_an_uncancelled_async_download_is_the_callers`: cleanup variants

### Parametrize lists cut down

- `test_consent_ledger.py::test_a_row_that_says_nothing_is_refused`: 6 to 3 cases

### Kept

- `test_audio_isolation.py`: KEEP 1: voice isolation ships off and sends nothing while off; KEEP 2: one job, and the cleaned copy is stored beside the original; KEEP 1: a refused consent sends nothing; 4 of 8 tests kept
- `test_consent_gate.py`: KEEP 1: the consent rules in order, against the ledger; 2 of 3 tests kept
- `test_consent_ledger.py`: KEEP 1: the consent rule: default, refusals, later grants and the recording's own answer; KEEP 2: simultaneous answers are both kept and an empty row is refused; KEEP 2: the migration is additive and safe to rerun; 7 of 11 tests kept
- `test_inline_transcribe_consent.py`: KEEP 1: researchers cannot post inline clips; refining stops when consent is withdrawn; 2 of 4 tests kept
- `test_media_transcribe_choice.py`: KEEP 1: a video with no readable sound is never sent; KEEP 2: no job nobody asked for, and the choice is stored on the row; KEEP 1: the backfill needs confirmation, its switch and an unpaused service; KEEP 6: ffmpeg reads one local file within caps and never a remote address; 8 of 19 tests kept
- `test_odia_script.py`: KEEP 2: Odia transcripts are converted exactly, idempotently and only for Odia; 4 of 10 tests kept
- `test_odia_script_backfill_db.py`: KEEP 2: the backfill counts first and converts only Odia; 1 of 2 tests kept
- `test_odia_store.py`: KEEP 2: detected Odia is stored converted and other languages are never touched; 2 of 3 tests kept
- `test_search_embedding_consent.py`: KEEP 1: transcripts and interviews without consent are never embedded; 4 of 6 tests kept
- `test_take_proposals_consent.py`: KEEP 1: no machine draft without consent; 2 of 2 tests kept
- `test_transcribe_only.py`: KEEP 1: transcribe-only queues no automatic translation and stands down queued ones, audited; 3 of 20 tests kept
- `test_transcript_contract.py`: KEEP 3: statuses, routes, example bodies and English fields match the shared contract; 5 of 19 tests kept
- `test_transcript_db.py`: KEEP 2: the pipeline end to end on a real database; KEEP 1: the budget alerts and pauses once; KEEP 1: removed recordings and refused consent send and ship nothing; KEEP 2: English edits need edit rights and refuse a stale revision; 6 of 17 tests kept
- `test_transcript_export.py`: KEEP 1: exports show cost only to admins and no words of a withheld recording; 4 of 8 tests kept
- `test_transcript_export_db.py`: KEEP 2: refused recordings export no words; filters and the streamed CSV work; 2 of 3 tests kept
- `test_transcript_pipeline.py`: KEEP 5: throttled keys move on, missing models fall back, refusals are final; KEEP 1: nothing sent to a model reaches a log line; KEEP 2: a missing or summarised translation is failed, never guessed; KEEP 2: answers and drafts keep only real citations; KEEP 1: the budget and consent are read before every send; KEEP 2: a completed result becomes turns whichever shape it arrived in; 12 of 47 tests kept
- `test_transcription_parity.py`: KEEP 3: every shared transcription file matches and is listed in both portals; 3 of 4 tests kept
- `test_transcription_pause.py`: KEEP 1: nothing reaches a provider while paused, and a missing row means paused; 2 of 3 tests kept
- `test_transcription_service.py`: KEEP 1: only normalised audio is uploaded; KEEP 5: throttling, refusals, budgets and adapter bugs move on or defer without crashing; KEEP 2: only a failed part is resent and parts stitch back in order; KEEP 1: the pause holds everything; 10 of 27 tests kept
- `test_transcription_service_portal.py`: KEEP 1: a missing settings row means paused and nothing is sent while paused; KEEP 2: no double payment for one recording; KEEP 1: recording and artisan consent decide every send and a failed read refuses; KEEP 2: refused recordings are kept; the ledger merge copies once; 12 of 22 tests kept
- `test_transcription_workdir.py`: KEEP 2: the sweep removes only our own stale files and a full disk refuses before any byte moves; 4 of 16 tests kept

## Media, uploads, storage and signing

19 files and 184 tests before; 18 files and 82 tests after.

### Deleted files

- `test_media_list_q.py`: media list text filter (3 tests)

### Deleted tests

`test_artisan_card_photo_bounds.py`

- `test_a_normal_photo_is_still_scaled_for_the_card`: happy path
- `test_card_pdf_renders_off_the_event_loop`: event-loop placement, performance

`test_media_cdn_permissions.py`

- `test_an_entitled_reader_gets_a_cdn_url`: allowed path

`test_media_cdn_signing.py`

- `test_the_lifetime_a_caller_asks_for_is_the_lifetime_signed`: signing parameters
- `test_inline_reads_stay_inline`: signing parameters
- `test_a_pem_with_escaped_newlines_signs_the_same_way`: signing parameters
- `test_with_the_switch_off_reads_stay_on_s3`: fallback to S3 when off or incomplete
- `test_an_incomplete_cdn_setting_falls_back_to_s3`: fallback to S3 when off or incomplete
- `test_a_signed_url_is_reused_for_the_same_window_as_before`: URL caching
- `test_a_download_redirects_to_the_cdn_with_the_same_cache_header`: redirect variants
- `test_a_preview_redirects_inline_to_the_cdn`: redirect variants

`test_media_derivation.py`

- `test_a_complete_provenance_is_kept_as_sent`: provenance passthrough details
- `test_the_engine_report_is_taken_as_the_engine_spells_it`: provenance passthrough details
- `test_an_ordinary_upload_names_no_original`: provenance passthrough details
- `test_a_missing_or_removed_original_is_not_found`: provenance passthrough details
- `test_only_a_photo_has_a_cleaned_copy`: provenance passthrough details
- `test_the_copy_remembers_whose_photo_it_was_even_through_a_second_cleaning`: lineage and list display
- `test_the_copy_takes_the_original_record_links_over_what_the_client_sent`: lineage and list display
- `test_lists_say_which_photos_have_cleaned_copies`: lineage and list display
- `test_a_cleaned_copy_downloads_as_a_cleaned_photo`: lineage and list display
- `test_deleting_media_answers_409_when_a_cleaned_copy_holds_the_original`: same rule as test 12 over HTTP

`test_media_naming.py`

- `test_an_old_capture_code_reads_as_the_convention`: convention details pinned by test_naming
- `test_a_section_recording_claims_no_question`: convention details pinned by test_naming
- `test_a_group_interview_is_named_for_its_head_count`: convention details pinned by test_naming
- `test_place_and_craft_come_from_loaded_relations`: convention details pinned by test_naming
- `test_an_upload_time_never_states_a_capture_time`: convention details pinned by test_naming
- `test_a_name_already_in_the_convention_is_kept`: convention details pinned by test_naming
- `test_a_transcript_is_the_clip_with_what_transcript`: convention details pinned by test_naming
- `test_first_of_a_colliding_group_is_not_numbered`: numbering variants
- `test_the_same_folder_names_the_same_way_whatever_order_the_rows_arrive_in`: numbering variants
- `test_rows_tied_to_the_microsecond_are_still_ordered`: numbering variants
- `test_naive_or_missing_createdat_does_not_crash_the_ordering`: numbering variants
- `test_a_transcript_is_numbered_against_its_own_folder`: numbering variants
- `test_a_group_of_any_size_is_fully_separated`: numbering variants
- `test_a_row_with_nothing_nameable_still_gets_a_numbered_name`: numbering variants
- `test_numbering_survives_a_gap_left_by_a_name_already_taken`: numbering variants
- `test_recorded_at_is_read_in_ist_to_the_minute`: formatting helpers
- `test_clip_stops_at_the_empty_string_and_not_at_the_budget`: formatting helpers
- `test_a_dot_in_a_name_is_not_mistaken_for_an_extension`: formatting helpers
- `test_a_real_extension_is_kept_and_lower_cased`: formatting helpers
- `test_folder_order_is_by_created_at_then_id`: formatting helpers
- `test_a_plain_dict_row_is_named_like_a_model_row`: formatting helpers

`test_media_queue_failed_clip.py`

- `test_an_unexpected_failure_shows_the_plain_reason_on_the_recording`: reason wording
- `test_a_job_with_attempts_left_leaves_the_recording_queued`: attempts-left variants
- `test_an_interrupted_job_with_attempts_left_is_requeued_and_the_recording_untouched`: attempts-left variants

`test_media_queue_lock_and_bounds.py`

- `test_the_heartbeat_stops_when_the_job_finishes`: heartbeat and requeue variants
- `test_a_stale_job_with_attempts_left_is_requeued`: heartbeat and requeue variants

`test_media_queue_refine_mode.py`

- `test_transcribe_and_translate_still_refines`: allowed path

`test_media_storage_private.py`

- `test_terraform_media_prefix_is_not_publicly_readable`: source-text checks of Terraform
- `test_terraform_aborts_abandoned_media_multipart_uploads`: source-text checks of Terraform
- `test_ordinary_field_types_are_still_presigned`: allowed types

`test_media_transcript_edit_stamp.py`

- `test_the_queue_does_not_clear_the_flag`: queue no-op
- `test_the_route_is_the_only_writer_of_the_stamps`: source sweep

`test_media_upload_bounds_routes.py`

- `test_the_two_routes_do_not_share_one_ceiling`: ceiling and wording details
- `test_the_dictation_refusal_names_the_route_that_does_accept_a_long_recording`: ceiling and wording details
- `test_the_measurement_refusal_names_the_action_that_clears_it_from_a_phone`: ceiling and wording details
- `test_a_clip_inside_the_limit_reaches_the_transcriber_whole`: happy paths
- `test_a_photograph_inside_the_limit_reaches_the_analyser_whole_with_its_dimension`: happy paths
- `test_the_unbounded_upload_shims_are_gone_from_the_services_module`: source-text check

`test_upload_bounds.py`

- `test_a_file_inside_the_limit_comes_back_whole`: reader edge cases
- `test_a_file_exactly_at_the_limit_is_accepted`: reader edge cases
- `test_an_empty_upload_returns_empty_rather_than_raising`: reader edge cases
- `test_the_multipart_envelope_does_not_cost_a_caller_their_upload`: reader edge cases
- `test_an_unusable_content_length_falls_through_to_the_loop`: reader edge cases
- `test_a_request_object_with_no_headers_at_all_is_simply_no_evidence`: reader edge cases
- `test_no_request_is_a_supported_call_and_still_bounded`: reader edge cases
- `test_the_read_is_chunked_rather_than_one_read_to_eof`: reader edge cases
- `test_the_refusal_is_one_sentence_naming_the_limit_in_mb`: refusal wording
- `test_the_purpose_names_the_thing_the_route_asked_for`: refusal wording
- `test_both_refusals_read_identically`: refusal wording
- `test_a_remedy_is_appended_as_a_second_sentence_and_does_not_replace_the_first`: refusal wording
- `test_a_site_that_passes_no_remedy_is_unchanged`: refusal wording
- `test_the_remedy_reaches_the_header_refusal_too`: refusal wording
- `test_a_remedy_stays_one_short_line`: refusal wording

`test_upload_landing.py`

- `test_an_upload_that_is_already_in_storage_completes_on_the_first_look`: happy paths
- `test_an_upload_that_lands_a_moment_late_is_waited_for`: happy paths

`test_web_capture.py`

- `test_a_clip_finds_its_question_by_metadata_then_by_either_clients_caption`: caption fallback variants
- `test_a_resp_clip_finds_its_question_by_caption`: caption fallback variants
- `test_the_newest_transcribed_clip_wins_and_empty_transcripts_are_skipped`: answer source bookkeeping
- `test_a_response_may_say_it_came_from_the_transcript_and_nothing_else`: answer source bookkeeping
- `test_upsert_stamps_the_source_on_a_new_answer_and_clears_it_on_a_typed_change`: answer source bookkeeping
- `test_a_notes_only_change_keeps_the_transcript_mark`: answer source bookkeeping
- `test_the_route_is_mounted_for_the_web_button`: route mount
- `test_a_linked_product_needs_no_typed_names_and_an_unlinked_one_still_does`: name and title derivation
- `test_the_server_fills_names_from_the_artisan_and_its_craft`: name and title derivation
- `test_an_explicit_craft_beats_the_artisans_own`: name and title derivation
- `test_an_interview_may_be_created_without_a_title`: name and title derivation
- `test_the_automatic_title_names_who_what_and_when`: name and title derivation
- `test_the_automatic_title_reads_the_first_artisan_and_the_instrument`: name and title derivation
- `test_a_question_maps_only_to_a_known_artisan_field`: question mapping routes
- `test_the_question_routes_write_and_clear_the_mapping`: question mapping routes
- `test_a_number_beside_the_outcome_wins_and_clears_the_flag`: flag consistency variants
- `test_an_edit_keeps_the_flag_and_the_number_consistent`: flag consistency variants
- `test_a_process_step_may_be_saved_without_a_name`: allowed paths and wiring
- `test_an_edit_may_send_a_blank_name_and_it_means_unchanged`: allowed paths and wiring
- `test_an_unchanged_link_keeps_drifted_names_so_a_contributor_can_edit`: allowed paths and wiring
- `test_the_update_route_hands_the_stored_artisan_to_the_reconcile`: allowed paths and wiring
- `test_apply_transcripts_by_the_creator_resubmits_a_sitting_sent_back`: resubmission and revision variants
- `test_the_edit_gate_lets_a_contributor_fill_and_writes_the_revision`: resubmission and revision variants

### Parametrize lists cut down

- `test_media_derivation.py::test_a_provenance_that_does_not_say_how_the_copy_was_made_is_refused`: 13 to 3 cases
- `test_media_file_missing.py::test_a_head_that_storage_refuses_or_cannot_find_reads_as_a_missing_file`: 5 to 3 cases

### Kept

- `test_artisan_card_photo_bounds.py`: KEEP 1: card photo reads are bounded and oversized pixel counts refused before decoding; 2 of 4 tests kept
- `test_media_cdn_permissions.py`: KEEP 1: a withheld file never gets a CDN URL; 1 of 2 tests kept
- `test_media_cdn_signing.py`: KEEP 1: CDN URLs are signed for the object with a verifiable policy; KEEP 1: backups are never CDN-signed and no URL crosses the switch; 4 of 12 tests kept
- `test_media_derivation.py`: KEEP 2: a derived copy must say how it was made and name its original; KEEP 1: the original's access rule governs its cleaned copy; KEEP 2: an original with a copy cannot be deleted; completion resolves the original first; 6 of 16 tests kept
- `test_media_file_missing.py`: KEEP 2: a refused or missing object reads as a missing file; 1 of 1 tests kept
- `test_media_naming.py`: KEEP 2: download names are S3-safe and never collide or lose their number; 3 of 24 tests kept
- `test_media_queue_failed_clip.py`: KEEP 2: an exhausted transcription job marks its recording failed; KEEP 2: measurement failures leave transcripts alone and one bad write never stops the sweep; 4 of 7 tests kept
- `test_media_queue_lock_and_bounds.py`: KEEP 2: running jobs keep their lock and exhausted jobs end; KEEP 1: a queued measurement never reads an oversized object into memory; 4 of 6 tests kept
- `test_media_queue_refine_mode.py`: KEEP 1: transcribe-only never pays for a refinement; 1 of 2 tests kept
- `test_media_record_access_gates.py`: KEEP 1: subset grants, reviewers, workshop tags and deleted sessions gate media writes and exports; 7 of 7 tests kept
- `test_media_record_access_reads.py`: KEEP 1: grant scope, removed media and view-only members on the read side; 6 of 6 tests kept
- `test_media_sha_lookup_db.py`: KEEP 2: a file is found by its digest; the route is dark until the flag and refuses bad digests; 2 of 2 tests kept
- `test_media_storage_private.py`: KEEP 1: media stays private: signed reads, bounded presigns, no permanent URLs anywhere; KEEP 1: script-capable types are never presigned and v2 presigns are bounded; 17 of 20 tests kept
- `test_media_transcript_edit_stamp.py`: KEEP 2: transcript edit stamps come from the server, never the client; 2 of 4 tests kept
- `test_media_upload_bounds_routes.py`: KEEP 1: oversized dictation clips and grid photos are refused before a provider is paid; 2 of 8 tests kept
- `test_upload_bounds.py`: KEEP 1: upload bodies are bounded by header and by stream; 4 of 19 tests kept
- `test_upload_landing.py`: KEEP 6: completion checks storage first and never records an upload that did not land; 4 of 6 tests kept
- `test_web_capture.py`: KEEP 3: transcript answers match the shared vectors; KEEP 2: clips land on their own question by link and fill only empty answers; KEEP 2: typed names and stored numbers are never wiped; KEEP 3: a new artisan needs an Aadhaar or an explicit outcome and bad numbers are refused; KEEP 2: the migration is additive and matches the schema; KEEP 1: volunteers are refused and the edit gate runs; 12 of 35 tests kept

## Questionnaire

10 files and 113 tests before; 9 files and 48 tests after.

### Deleted files

- `test_questionnaire_form_contract.py`: every remaining check reads client or route source as text, or checks a descriptive JSON for self-consistency

### Deleted tests

`test_questionnaire_chips.py`

- `test_the_chips_name_the_section_the_form_the_people_the_day_and_the_workshop`: chip display
- `test_who_answered_comes_before_who_was_present_and_a_question_names_its_section`: chip display
- `test_the_capture_day_is_shown_only_when_it_is_not_the_session_day_and_is_read_in_india_time`: chip display
- `test_a_take_with_no_session_and_no_targets_still_has_chips`: chip display
- `test_repeated_and_comma_separated_values_are_one_list`: filter parsing variants
- `test_a_bad_value_is_a_validation_failure`: filter parsing variants
- `test_what_narrows_a_form_and_what_narrows_its_sessions`: narrowing description

`test_questionnaire_consolidation.py`

- `test_sections_and_questions_read_in_questionnaire_order_not_by_interview`: ordering, attribution and dating details
- `test_conflicting_answers_are_ordered_most_recent_first`: ordering, attribution and dating details
- `test_one_answer_repeated_verbatim_is_not_a_conflict`: ordering, attribution and dating details
- `test_solo_sitting_answer_is_attributed_to_the_artisan`: ordering, attribution and dating details
- `test_attribution_is_a_function_of_the_sitting_size_only`: ordering, attribution and dating details
- `test_every_answer_row_names_its_source_and_date`: ordering, attribution and dating details
- `test_date_basis_is_reported_when_interview_date_is_absent`: ordering, attribution and dating details
- `test_interview_date_wins_when_present`: ordering, attribution and dating details
- `test_clip_naming_a_question_lands_on_that_question`: ordering, attribution and dating details
- `test_clip_naming_only_a_section_lands_on_the_section_not_a_question`: ordering, attribution and dating details
- `test_csv_has_one_row_per_answer_so_a_conflict_stays_legible`: ordering, attribution and dating details
- `test_csv_spells_out_unattributable_answers`: ordering, attribution and dating details
- `test_csv_carries_recordings_and_their_transcripts`: ordering, attribution and dating details
- `test_unknown_artisan_yields_none`: ordering, attribution and dating details
- `test_a_consolidated_document_groups_by_instrument_before_section`: grouping and column details
- `test_the_csv_header_and_every_row_have_the_same_width`: grouping and column details
- `test_the_questionnaire_column_carries_the_instrument_title`: grouping and column details
- `test_a_clip_tagged_with_a_section_code_resolves_within_its_own_instrument`: grouping and column details

`test_questionnaire_core.py`

- `test_the_role_may_be_an_enum`: role plumbing
- `test_ministry_admin_authoring_is_withheld_on_designer_portal_android_only`: role plumbing
- `test_the_content_admins_are_the_portals_own`: role plumbing
- `test_what_is_never_locked`: binding and override details
- `test_the_resolution_order`: binding and override details
- `test_several_bindings_and_no_primary_show_the_picker_grouped_by_kind`: binding and override details
- `test_a_form_that_may_not_be_offered_is_skipped`: binding and override details
- `test_the_section_override_keeps_three_states`: binding and override details
- `test_a_guest_needs_a_name_and_self_is_the_caller`: guest, rich text and alias details
- `test_rich_text_flattens_with_designer_portal_rules`: guest, rich text and alias details
- `test_an_answer_keeps_its_text_and_flattens_a_document_sent_alone`: guest, rich text and alias details
- `test_the_override_is_the_shared_status_and_the_old_alias_is_read_as_completed`: guest, rich text and alias details
- `test_a_phone_reports_what_its_outbox_holds_in_four_headers_and_is_written_once_a_minute`: header and digest parsing
- `test_a_sha_lookup_takes_up_to_fifty_hex_digests_and_lowers_them`: header and digest parsing

`test_questionnaire_feature_parity.py`

- `test_only_designer_portal_android_may_be_not_applicable`: matrix rule detail
- `test_every_required_client_has_its_marker`: source-text markers in the clients

`test_questionnaire_filters_db.py`

- `test_the_sessions_list_filters_by_state_and_counts_every_state`: state counts display
- `test_the_latest_outbox_report_per_install_is_kept_and_listed_oldest_first`: outbox report listing
- `test_the_forms_library_and_the_filter_options`: options listing
- `test_a_page_costs_the_same_reads_for_three_takes_or_eleven`: read counts, performance

`test_questionnaire_live_fixes.py`

- `test_m19_an_interviews_media_relation_reads_live_files_only`: same fix as test 1

`test_questionnaire_parity.py`

- `test_the_package_imports_no_portal_code`: import hygiene
- `test_a_port_patch_reaches_the_portal_module`: wiring detail

`test_questionnaire_schema_parity.py`

- `test_the_shared_reference_has_blocks`: meta check
- `test_the_migration_of_the_unification_exists_in_this_portal`: migration presence check

`test_questionnaire_start_sheet_contract.py`

- `test_the_portal_form_contract_does_not_declare_the_start_sheet_again`: contract duplication meta check

### Kept

- `test_questionnaire_chips.py`: KEEP 3: the shared chip vectors and filter keys are the server's; KEEP 1: filter values are bound and escaped, never inlined; 5 of 12 tests kept
- `test_questionnaire_consolidation.py`: KEEP 2: every answer is present, conflicts are kept, unfiled clips are listed; KEEP 2: group answers are never attributed to one artisan; KEEP 2: every CSV row matches the header; KEEP 1: the payload carries no identity numbers; 6 of 24 tests kept
- `test_questionnaire_core.py`: KEEP 1: only the author or a content admin changes a form; KEEP 1: answered text is locked to others and every answer has exactly one owner; KEEP 3: kinds and vocabularies match the shared JSON; KEEP 2: section takes are counted once and record-by is never null; 9 of 23 tests kept
- `test_questionnaire_feature_parity.py`: KEEP 3: the feature registry is complete and served by this portal; 2 of 4 tests kept
- `test_questionnaire_filters_db.py`: KEEP 5: session and recording lists filter and page to the last row; KEEP 2: digest lookups and whole-session takes count correctly; 5 of 9 tests kept
- `test_questionnaire_live_fixes.py`: KEEP 6: one regression test per shipped questionnaire fix; 11 of 12 tests kept
- `test_questionnaire_parity.py`: KEEP 3: every shared questionnaire file matches and is listed in both portals; KEEP 3: each portal serves the ports; 4 of 6 tests kept
- `test_questionnaire_schema_parity.py`: KEEP 3: the shared schema blocks, tables and enums are in this portal; 3 of 5 tests kept
- `test_questionnaire_start_sheet_contract.py`: KEEP 3: the start sheet matches the shared contract and is stored where the portal files a session; 3 of 4 tests kept

## Questionnaire v2, instruments, workbooks and interviews

37 files and 330 tests before; 37 files and 179 tests after.

### Deleted tests

`test_artisan_questionnaire_instruments.py`

- `test_the_instruments_own_picker_order_decides_which_account_reads_first`: ordering and title details
- `test_two_instruments_sharing_a_picker_position_still_do_not_interleave`: ordering and title details
- `test_one_instruments_answers_still_read_in_section_then_question_order`: ordering and title details
- `test_every_answer_names_the_instrument_it_was_given_on`: ordering and title details
- `test_an_instrument_row_that_cannot_be_read_costs_the_title_and_nothing_else`: ordering and title details
- `test_a_blank_answer_is_still_dropped_before_it_is_ever_ordered`: ordering and title details

`test_interview_merge.py`

- `test_a_colliding_edit_is_refused_by_name`: conflict reporting variants
- `test_an_identical_answer_on_both_sides_is_not_a_conflict`: conflict reporting variants
- `test_every_conflicting_question_is_named_not_merely_the_first`: conflict reporting variants
- `test_an_unknown_interview_on_either_side_is_a_404`: 404 detail
- `test_the_fold_leaves_a_ledger_entry_naming_where_the_interview_went`: ledger entry detail
- `test_a_saved_interview_comes_back_with_playable_recordings`: playback happy paths
- `test_the_surviving_interview_from_a_merge_is_playable_too`: playback happy paths

`test_interview_workshop_scope.py`

- `test_one_workshop_in_scope_lists_only_that_workshops_interviews`: scope parameter variants
- `test_several_workshops_are_one_scope_and_one_request`: scope parameter variants
- `test_no_scope_lists_every_workshop_rather_than_none_of_them`: scope parameter variants
- `test_the_reserved_none_names_the_interviews_linked_to_no_workshop`: scope parameter variants
- `test_a_real_workshop_and_the_reserved_none_together_widen_to_both`: scope parameter variants
- `test_both_spellings_the_clients_build_are_accepted`: scope parameter variants
- `test_the_singular_workshop_id_still_narrows_for_every_existing_caller`: scope parameter variants
- `test_singular_and_plural_sent_together_both_narrow`: scope parameter variants
- `test_the_scope_survives_a_free_text_search`: scope parameter variants

`test_question_display_code.py`

- `test_a_section_code_ending_in_digits_numbers_after_its_own_prefix`: numbering format
- `test_an_all_digit_stamp_never_overflows_and_counts_up_by_one`: numbering format

`test_questionnaire_author_delete.py`

- `test_a_form_with_no_recorded_author_is_deleted_from_by_a_content_admin_alone`: same rule as test 4

`test_questionnaire_contract.py`

- `test_the_session_example_carries_no_typed_title_input`: example field detail

`test_questionnaire_instruments_migration.py`

- `test_the_question_with_no_section_is_adopted_like_every_other`: variant of test 1
- `test_the_instrument_is_created_owned_by_the_master_admin_and_is_the_default`: ownership detail
- `test_a_second_run_does_not_re_assert_the_default_on_the_second_workshop`: rerun variant of test 9

`test_questionnaire_library_db.py`

- `test_scopes_sharing_kind_and_the_deleted_list`: listing and count details
- `test_the_annexure_groups_by_kind_and_reads_live_sessions_only`: listing and count details
- `test_the_readers_count_a_sessions_answers_and_takes_c10`: listing and count details

`test_questionnaire_options_route.py`

- `test_options_is_declared_above_the_parameterised_form_route`: route order, covered by test 1
- `test_the_shared_handset_still_asks_for_this_path`: source-text check of the handset

`test_questionnaire_review_db.py`

- `test_a_whole_session_take_marks_no_section`: variant

`test_questionnaire_scope.py`

- `test_listing_sections_narrows_to_the_resolved_instrument`: listing and default resolution details
- `test_listing_sections_with_no_instrument_named_lands_on_the_default`: listing and default resolution details
- `test_the_interview_list_filter_is_a_plain_key_that_survives_a_free_text_search`: listing and default resolution details
- `test_the_completion_payload_names_the_instrument_it_is_about_and_has_no_duplicate_section_codes`: listing and default resolution details
- `test_an_artisan_outside_the_selected_workshops_gets_the_matrix_without_artisan_rows`: listing and default resolution details
- `test_completion_scoped_to_one_workshop_reads_the_instrument_that_workshop_is_bound_to`: listing and default resolution details
- `test_completion_for_a_workshop_bound_to_a_missing_instrument_falls_back_to_the_default`: listing and default resolution details
- `test_an_artisan_that_does_not_exist_is_still_not_found`: listing and default resolution details
- `test_an_interview_create_with_no_questionnaire_lands_on_the_default`: listing and default resolution details
- `test_a_question_reorder_returns_the_sections_of_its_own_instrument`: reorder and position details
- `test_adding_a_section_without_naming_an_instrument_lands_on_the_default`: reorder and position details
- `test_a_new_sections_position_is_computed_within_its_own_instrument`: reorder and position details
- `test_a_rebind_with_reassign_cancels_a_questionnaire_only_task_and_empties_a_mixed_one`: rebind variants
- `test_detaching_a_workshop_is_allowed_and_leaves_it_on_the_default`: rebind variants

`test_questionnaire_seed.py`

- `test_the_third_workshop_corpus_is_twenty_two_sections_and_eighty_one_questions`: corpus contents and reorder details
- `test_both_committed_corpora_seed_into_one_database_without_colliding`: corpus contents and reorder details
- `test_section_v_questions_are_seeded_as_plain_prompts`: corpus contents and reorder details
- `test_an_unanswered_question_is_reworded`: corpus contents and reorder details
- `test_a_section_removed_from_the_corpus_is_kept_active_and_parked_above_the_corpus`: corpus contents and reorder details
- `test_reordering_the_corpus_does_not_collide_on_the_scoped_sort_order_unique`: corpus contents and reorder details
- `test_the_movers_only_counterexample_does_not_raise`: corpus contents and reorder details

`test_questionnaire_seed_w4.py`

- `test_the_fourth_corpus_parses_into_23_sections_and_108_questions`: corpus contents
- `test_the_fourth_corpus_keeps_every_third_section_and_appends_its_stone_questions`: corpus contents
- `test_the_fourth_instrument_seeds_108_questions_keeping_shared_ctw3_codes`: corpus contents
- `test_moving_the_fourth_from_the_third_corpus_updates_rows_in_place`: corpus contents
- `test_the_fourth_instrument_is_owned_by_the_named_master_admin`: corpus contents
- `test_the_seeder_and_the_data_load_describe_the_instrument_identically`: corpus contents

`test_questionnaire_unify_db.py`

- `test_typed_answers_cover_a_question_and_recordings_are_preferred`: coverage and history details
- `test_the_form_resolution_and_the_workshop_mirror`: coverage and history details
- `test_recording_history_lists_every_event`: coverage and history details

`test_questionnaire_v2_coverage.py`

- `test_positions_are_per_artisan_and_target_and_a_continuation_shares_its_parent`: position and snapshot details
- `test_the_hierarchy_rule_and_present_subjects_and_titles_never_count`: position and snapshot details
- `test_the_primary_take_rule_in_order`: position and snapshot details
- `test_the_snapshot_carries_edits_and_removals_since_a_sequence`: position and snapshot details

`test_questionnaire_v2_fieldwork_scenarios.py`

- `test_a_group_sitting_continues_as_solos_and_then_with_another_researcher`: further scenario variants
- `test_a_question_recorded_again_on_later_days_is_reported_preselects_its_reason_and_keeps_every_take`: further scenario variants
- `test_section_and_question_takes_follow_the_hierarchy_rule_and_a_group_answer_stays_a_group_answer`: further scenario variants
- `test_the_record_and_the_workshop_grid_cost_a_fixed_number_of_statements_however_many_sessions`: statement counts, performance
- `test_amendment_2_rule_3_a_professor_makes_their_own_form_and_uses_it_but_only_admins_bind`: amendment rules covered by test_questionnaire_core and test_questionnaire_scope
- `test_amendment_2_rule_4_a_typed_answer_with_text_covers_its_question_and_section`: amendment rules covered by test_questionnaire_core and test_questionnaire_scope

`test_questionnaire_v2_fix_round.py`

- `test_questionnaire_session_is_the_interview_for_review`: review wording
- `test_return_with_a_coded_reason_needs_no_comments`: review wording

`test_questionnaire_v2_sessions.py`

- `test_the_title_is_generated_from_the_fields_and_follows_every_change`: title generation, covered by test_naming
- `test_open_match_finds_a_same_day_overlapping_session_by_any_researcher`: open-match helper
- `test_progress_counts_questions_once_for_the_group_and_a_section_take_answers_all`: progress counts

`test_questionnaire_v2_shims.py`

- `test_the_resolver_ranks_prompt_text_before_position_even_after_a_reorder`: resolver ranking details
- `test_the_resolver_uses_metadata_then_transcript_then_filename_then_section_and_else_asks`: resolver ranking details

`test_questionnaire_v2_switch_on.py`

- `test_c7_the_config_carries_the_per_platform_build_minimums`: build-minimum and version bookkeeping
- `test_h22_the_middleware_notes_a_signed_in_build_once_per_window`: build-minimum and version bookkeeping
- `test_h22_app_versions_are_upserted_and_summarised_for_the_admin`: build-minimum and version bookkeeping
- `test_h13_inbox_rows_carry_the_other_take_and_h14_file_it_files_a_take_and_a_clip`: inbox and snapshot contents
- `test_m3_the_snapshot_lists_every_changed_recording_and_m9_only_a_verified_hash_is_identical`: inbox and snapshot contents
- `test_m5_an_offset_older_than_seven_days_marks_the_time_estimated`: offset estimation
- `test_m5_complete_reads_the_offset_age_and_m6_the_transcription_job_is_written_with_the_take`: offset estimation
- `test_m16_a_file_name_reads_the_frozen_display_code_after_a_section_rename`: file name and record display
- `test_m17_the_record_lists_a_reworded_question_once_and_a_deleted_one_as_not_live`: file name and record display
- `test_m26_serializing_takes_costs_a_fixed_number_of_reads`: read counts, performance
- `test_m27_session_insights_return_the_takes_summaries`: summaries, dates and report day
- `test_low_set_dates_is_one_row_per_workshop_day`: summaries, dates and report day
- `test_low_the_checksum_filler_writes_the_verified_sha_the_dedup_reads`: summaries, dates and report day
- `test_low_an_approved_report_is_computed_as_of_a_fixed_day`: summaries, dates and report day

`test_questionnaire_workbook_import.py`

- `test_a_new_workbook_writes_sections_then_questions_in_sheet_order`: create-path details
- `test_helpText_and_isRequired_reach_the_create_call`: create-path details
- `test_a_help_text_over_the_cap_is_clipped_and_reported`: create-path details
- `test_every_question_create_carries_sectionCode_and_sectionTitle`: create-path details
- `test_a_section_rename_updates_every_question_under_it`: create-path details
- `test_every_existing_section_is_negated_before_any_positive_sort_order_is_written`: create-path details
- `test_a_retired_section_reports_what_still_points_at_it`: edit variants
- `test_rewording_an_unanswered_question_is_a_plain_update`: edit variants
- `test_deleting_an_unanswered_question_really_deletes_it`: edit variants
- `test_a_blank_answer_row_does_not_count_as_answered`: edit variants
- `test_a_note_with_no_answer_text_still_counts_as_answered`: edit variants
- `test_a_question_switched_off_by_the_builder_is_reactivated_by_the_workbook`: edit variants
- `test_an_unknown_question_id_imports_as_new_and_reports_it`: id fallback details
- `test_the_prompt_fallback_matches_active_questions_only`: id fallback details
- `test_the_report_carries_every_key_the_client_renders`: report and help-text details
- `test_sections_means_the_same_thing_on_both_paths`: report and help-text details
- `test_a_created_question_keeps_its_help_text_and_required_flag`: report and help-text details
- `test_clearing_help_text_through_the_editor_actually_clears_it`: report and help-text details
- `test_omitting_help_text_from_a_patch_leaves_it_alone`: report and help-text details

`test_questionnaire_workbook_routes.py`

- `test_the_pro_forma_downloads_as_a_workbook_with_a_filename_on_it`: download details
- `test_a_download_for_a_questionnaire_that_is_gone_is_a_404_not_a_500`: download details
- `test_an_empty_upload_is_a_422_that_says_what_to_attach`: refusal wording
- `test_an_old_xls_renamed_to_xlsx_gets_the_save_as_message`: refusal wording
- `test_a_workbook_with_no_question_column_is_a_422_naming_the_column`: refusal wording
- `test_the_title_and_description_are_read_off_the_multipart_body_not_the_query_string`: parameter and 404 details
- `test_a_reupload_over_a_questionnaire_that_is_gone_is_a_404`: parameter and 404 details

`test_questionnaire_workshop_binding.py`

- `test_every_read_path_accepts_the_workshop_it_is_being_asked_about`: default-path variants
- `test_the_write_path_still_passes_the_workshop_it_always_did`: default-path variants
- `test_no_workshop_and_no_instrument_still_means_the_default`: default-path variants
- `test_an_unbound_workshop_falls_through_to_the_default`: default-path variants

`test_questionnaire_xlsx.py`

- `test_the_pro_forma_opens_without_repair`: template details
- `test_a_help_text_starting_with_equals_survives`: template details
- `test_sheet_titles_are_legal_and_unique`: template details
- `test_the_pro_forma_has_no_example_questions`: template details
- `test_the_worked_example_has_no_answer_in_it`: template details
- `test_the_instructions_sheet_says_retired_rows_appear`: template details
- `test_it_round_trips_twice`: parser variants
- `test_a_renamed_reordered_and_pushed_down_header_still_reads`: parser variants
- `test_a_section_carries_down_blank_rows`: parser variants
- `test_a_question_before_any_section_is_filed_under_general_with_a_warning`: parser variants
- `test_an_unreadable_required_value_is_a_warning_with_its_excel_row_number`: parser variants
- `test_a_formula_with_no_cached_result_is_reported_as_a_formula_not_as_blank`: parser variants
- `test_an_old_xls_gets_the_save_as_message`: refusal wording
- `test_a_pdf_gets_the_not_a_workbook_message`: refusal wording
- `test_a_duplicate_question_id_imports_as_new_and_says_so`: refusal wording
- `test_the_question_set_has_blank_question_ids_and_a_blank_questionnaire_id`: details-sheet and file name details
- `test_extra_details_rows_do_not_collide_with_the_description`: details-sheet and file name details
- `test_two_downloads_of_one_questionnaire_have_different_filenames`: details-sheet and file name details
- `test_the_details_sheet_is_named_so_the_parser_finds_it_again`: details-sheet and file name details

`test_questionnaire_xlsx_dimension_bounds.py`

- `test_a_declared_dimension_does_not_pad_every_row_to_its_width`: ordinary-read path

`test_reconcile_interview_set_keys.py`

- `test_reconcile_groups_by_instrument`: grouping and write-back details
- `test_the_write_back_puts_a_string_in_the_text_column_not_the_slot_tuple`: grouping and write-back details
- `test_the_instrument_is_never_written_back_onto_the_interview`: grouping and write-back details
- `test_an_interview_with_no_artisans_is_left_out_of_the_slots_entirely`: grouping and write-back details
- `test_the_slot_is_the_exact_column_pair_the_database_enforces`: grouping and write-back details

### Kept

- `test_artisan_questionnaire_instruments.py`: KEEP 2: answers of two instruments never interleave and existing answer fields are untouched; 2 of 8 tests kept
- `test_interview_merge.py`: KEEP 2: merges move everything, drop nothing, and a conflicting merge writes nothing; KEEP 2: cross-instrument and self merges are refused; KEEP 1: strangers and former authors cannot merge or read others' URLs; 10 of 17 tests kept
- `test_interview_workshop_scope.py`: KEEP 1: the workshop scope narrows the read predicate and never displaces it; KEEP 5: the capped page states its total; 3 of 12 tests kept
- `test_question_display_code.py`: KEEP 2: new codes never collide and the backfill keeps referenced codes; 2 of 4 tests kept
- `test_questionnaire_author_delete.py`: KEEP 1: only the author or a content admin deletes, edits and restores; 5 of 6 tests kept
- `test_questionnaire_contract.py`: KEEP 3: the v2 contract examples, routes, error codes and dark media shapes; 4 of 5 tests kept
- `test_questionnaire_instruments_migration.py`: KEEP 2: the instruments migration adopts everything, rewrites nothing, scopes uniques and reruns safely; 8 of 11 tests kept
- `test_questionnaire_library_db.py`: KEEP 2: soft delete, reuse, bundle import and hand-filled workbooks in the database; 4 of 7 tests kept
- `test_questionnaire_options_route.py`: KEEP 3: the options route answers the shared shape; 1 of 3 tests kept
- `test_questionnaire_review_db.py`: KEEP 5: the review lists what is left and the takes waiting for a decision; 1 of 2 tests kept
- `test_questionnaire_scope.py`: KEEP 1: bound workshops use their instrument and only managers override it; sittings never fold across instruments; KEEP 2: answers, sections and questions never cross instruments and duplicates are a 409; KEEP 2: tasks and bindings stay within one live instrument; 12 of 26 tests kept
- `test_questionnaire_seed.py`: KEEP 2: reseeding changes nothing, never touches other instruments or rewords answers; KEEP 2: bad corpora are refused before writing and the default is never set; 6 of 13 tests kept
- `test_questionnaire_seed_w4.py`: KEEP 2: reseeding the fourth instrument changes nothing and leaves the third alone; 2 of 8 tests kept
- `test_questionnaire_session_place_db.py`: KEEP 2: session place, crafts and record-by are written and kept on edit; 3 of 3 tests kept
- `test_questionnaire_unify_backfill.py`: KEEP 2: the unify backfill binds every workshop; 1 of 1 tests kept
- `test_questionnaire_unify_db.py`: KEEP 2: guests save, registration moves rows atomically, locks hold, deletes restore, finish never blocks; 5 of 8 tests kept
- `test_questionnaire_v2_answers.py`: KEEP 2: answers are per item and prefill or group takes never overwrite a person; 3 of 3 tests kept
- `test_questionnaire_v2_backfill.py`: KEEP 2: the v2 backfill dry-runs, applies, undoes, and purges only verified old copies; 3 of 3 tests kept
- `test_questionnaire_v2_complete.py`: KEEP 2: presign and complete are idempotent, atomic, deadlock-free and never refuse a late clip; 7 of 7 tests kept
- `test_questionnaire_v2_coverage.py`: KEEP 2: removed media is invisible, lineage survives a reword, the grid counts answered questions; 3 of 7 tests kept
- `test_questionnaire_v2_fieldwork_scenarios.py`: KEEP 5: shared sessions, late offline takes and guests are recorded once and placed right; KEEP 1: answers are locked to their author and refused consent is never sent; KEEP 2: the admin section override keeps three states; KEEP 2: an unbound workshop gets its type's default form; 9 of 15 tests kept
- `test_questionnaire_v2_fix_round.py`: KEEP 6: paused dictation sends nothing and the checksum backfill is safe; 3 of 5 tests kept
- `test_questionnaire_v2_merge.py`: KEEP 2: session and artisan merges move everything with the clash rule; 2 of 2 tests kept
- `test_questionnaire_v2_recordings.py`: KEEP 2: recording decisions are logged, same-session copies merge, the corpus round-trips; 3 of 3 tests kept
- `test_questionnaire_v2_review.py`: KEEP 5: approval is refused until content and decisions exist, and cascades otherwise; 1 of 1 tests kept
- `test_questionnaire_v2_sessions.py`: KEEP 2: a repeated client key is the same session and an empty session with an upload is kept; KEEP 3: a client title is refused; KEEP 1: joins, volunteers and scanned codes respect the session lead; 6 of 9 tests kept
- `test_questionnaire_v2_shims.py`: KEEP 3: old clients create sessions and recordings safely and never place a clip by title; 4 of 6 tests kept
- `test_questionnaire_v2_switch_on.py`: KEEP 6: take replacement, decisions, merges, multipart restarts and old creates; KEEP 6: coverage, consent requeues, relinks and re-review; KEEP 6: permissioned answers, live instruments, atomic artisan merges; KEEP 6: upload completion, intents, join guesses, conflicts and checksum hosts; 21 of 35 tests kept
- `test_questionnaire_v2_take_authority.py`: KEEP 1: who may file, restore and see a session's takes and codes; 5 of 5 tests kept
- `test_questionnaire_workbook_import.py`: KEEP 2: the workbook import never writes answers; KEEP 2: sections are never left negative, deleted or touched when orphaned; KEEP 2: answered questions are retired or superseded, never rewritten or revived; KEEP 2: a pro forma round-trips stably; KEEP 6: recorded questions are superseded or retired, counted by lineage, in one transaction; 14 of 33 tests kept
- `test_questionnaire_workbook_routes.py`: KEEP 1: wrong files, foreign workbooks and oversized uploads are refused before writing; KEEP 5: an uploaded pro forma creates a questionnaire; 4 of 11 tests kept
- `test_questionnaire_workshop_binding.py`: KEEP 2: bindings resolve the right instrument and reads agree with writes; 3 of 7 tests kept
- `test_questionnaire_xlsx.py`: KEEP 2: workbooks carry no illegal code points or formulas; KEEP 2: the pro forma round-trips and bad rows are reported, never dropped; KEEP 1: question sets and instrument workbooks carry no answers; 7 of 26 tests kept
- `test_questionnaire_xlsx_dimension_bounds.py`: KEEP 1: oversized or inflating workbooks are cut or refused; 3 of 4 tests kept
- `test_reconcile_interview_set_keys.py`: KEEP 2: the reconcile script folds only real duplicates, writes nothing on a dry run and refuses unsafe runs; 5 of 10 tests kept
- `test_shim_attach_membership.py`: KEEP 6: only a session's own researchers attach to it; 3 of 3 tests kept
- `test_w4_apply_db.py`: KEEP 2: the fourth-instrument apply plans first and is idempotent; 1 of 1 tests kept

## Reports (A to O)

4 files and 47 tests before; 4 files and 17 tests after.

### Deleted tests

`test_report_budget.py`

- `test_the_report_is_one_workbook_with_no_companion_and_no_zip`: workbook layout and formatting details
- `test_transcripts_hold_every_turn_with_its_translation_directly_beneath`: workbook layout and formatting details
- `test_speaker_names_are_bold_in_both_transcription_and_translation`: workbook layout and formatting details
- `test_transcript_links_are_one_set_per_recording`: workbook layout and formatting details
- `test_rich_strings_never_carry_an_empty_or_lone_run`: workbook layout and formatting details
- `test_a_long_cell_stops_at_a_thousand_characters_with_a_full_text_link`: workbook layout and formatting details
- `test_a_long_cell_without_a_link_still_stops_at_a_thousand_characters`: workbook layout and formatting details
- `test_everything_has_every_field_row_and_no_per_row_links`: workbook layout and formatting details
- `test_a_sheet_over_the_link_cap_writes_web_addresses_as_text_with_a_banner`: workbook layout and formatting details
- `test_a_small_sheet_under_the_cap_keeps_live_links`: workbook layout and formatting details
- `test_every_sheet_is_a_table_however_large_and_empty_sheets_too`: workbook layout and formatting details
- `test_technical_columns_go_to_one_provenance_sheet_keyed_by_sheet_and_record_id`: workbook layout and formatting details
- `test_rich_runs_never_carry_an_empty_font`: workbook layout and formatting details
- `test_every_segment_is_its_own_turn_row`: workbook layout and formatting details
- `test_the_whole_transcript_row_previews_the_dialogue_and_links_the_full_text`: workbook layout and formatting details
- `test_row_kinds_survive_in_the_writer`: workbook layout and formatting details
- `test_a_streamed_sheet_with_links_and_no_count_is_counted_then_written`: workbook layout and formatting details

`test_report_coverage.py`

- `test_every_questionnaire_definition_is_in_the_question_bank`: question bank snapshots
- `test_the_question_bank_snapshot_is_this_portals_definitions`: question bank snapshots

`test_report_i18n.py`

- `test_required_keys_exist_in_both_locales`: wording and script checks
- `test_hindi_is_devanagari`: wording and script checks
- `test_generated_descriptions_follow_patterns`: wording and script checks
- `test_a_recording_with_no_speech_has_its_own_label_in_both_locales`: wording and script checks
- `test_translator_contract`: wording and script checks
- `test_every_registered_sheet_and_column_has_hindi`: wording and script checks
- `test_every_literal_key_in_report_code_has_hindi`: wording and script checks

`test_report_options_matrix.py`

- `test_ticking_everything_yields_every_sheet_and_extra`: default and label variants
- `test_the_default_report_ticks_every_sheet_and_every_extra`: default and label variants
- `test_dialog_labels_are_the_names_in_the_workbook`: default and label variants
- `test_the_switches_round_trip`: default and label variants

### Kept

- `test_report_budget.py`: KEEP 2: the default report keeps its budgets and opens without repair; KEEP 2: data rows carry no formulas and the link cap holds across sheets; KEEP 2: a production-sized report keeps every budget, run by its own CI job; 5 of 22 tests kept
- `test_report_coverage.py`: KEEP 2: every model and field is exported or excluded and the audit is current; KEEP 1: secrets never reach a sheet; 5 of 7 tests kept
- `test_report_i18n.py`: KEEP 2: every Hindi key exists, placeholders match and sheet names are legal; 3 of 10 tests kept
- `test_report_options_matrix.py`: KEEP 2: every ticked sheet and extra round-trips, through the worker and with filters; 4 of 8 tests kept

## Data report, exports, packs, schedules and shares

20 files and 169 tests before; 19 files and 71 tests after.

### Deleted files

- `test_export_order.py`: read ordering and concurrency, performance (2 tests)

### Deleted tests

`test_data_report_bounds.py`

- `test_the_json_preview_cuts_each_sheet_and_says_how_many_rows_the_download_has`: preview cut details
- `test_one_build_serves_the_preview_every_search_the_csv_and_the_xlsx`: build caching, performance
- `test_concurrent_asks_for_one_folder_share_one_build`: build caching, performance
- `test_new_data_rebuilds_the_report`: build caching, performance
- `test_trimming_the_heap_never_fails_a_request`: heap trimming
- `test_malloc_trim_is_only_looked_for_on_linux`: heap trimming

`test_data_report_db.py`

- `test_ten_root_reports_keep_statements_and_memory_flat`: statement counts and memory, performance

`test_data_report_go.py`

- `test_both_report_routers_are_mounted`: router mount
- `test_an_unknown_kind_is_404`: 404 and type details
- `test_go_media_json_names_the_real_media_type`: 404 and type details

`test_data_report_go_db.py`

- `test_open_answers_404_for_a_record_that_does_not_exist`: 404 variants

`test_data_report_options.py`

- `test_stored_options_keep_only_the_known_choices`: option effect details covered by test_report_options_matrix
- `test_file_name_is_a_plain_leaf_ending_in_xlsx`: option effect details covered by test_report_options_matrix
- `test_original_answers_drop_the_english_columns`: option effect details covered by test_report_options_matrix
- `test_english_answers_drop_the_original_where_an_english_twin_exists`: option effect details covered by test_report_options_matrix
- `test_links_off_drops_url_columns_and_keeps_the_cap_note`: option effect details covered by test_report_options_matrix
- `test_filtered_rows_keep_only_matches_without_the_preview_cap`: option effect details covered by test_report_options_matrix
- `test_sheets_pick_by_name_in_any_case`: option effect details covered by test_report_options_matrix

`test_data_report_paging.py`

- `test_the_first_page_without_an_offset_is_unchanged`: first-page and cap-note details
- `test_a_cap_note_rides_only_on_the_first_and_last_pages`: first-page and cap-note details

`test_data_report_parity.py`

- `test_portal_differences_come_from_config_only`: source-text check of portal config

`test_export_interview_folders.py`

- `test_no_interview_folder_is_disambiguated_by_a_bare_numeral`: naming and query details
- `test_a_single_instrument_repository_still_reads_exactly_as_it_always_did`: naming and query details
- `test_the_export_asks_for_the_instrument_relation_it_reads`: naming and query details

`test_manifest_stream.py`

- `test_an_entry_whose_text_contains_newlines_still_occupies_one_line`: stream encoding details
- `test_non_ascii_is_sent_as_itself_not_as_escapes`: stream encoding details
- `test_the_counts_and_the_flag_arrive_before_the_body`: stream encoding details
- `test_the_entries_are_released_as_they_are_encoded`: stream encoding details
- `test_the_streamed_manifest_reports_truncation_in_its_header`: header details

`test_report_pack_hindi.py`

- `test_a_hindi_summary_draws_devanagari_in_the_bundled_noto_face`: Hindi wording, fonts and shaping
- `test_the_summary_stays_english_by_default`: Hindi wording, fonts and shaping
- `test_canvas_strings_switch_to_the_script_face`: Hindi wording, fonts and shaping
- `test_hindi_dates_name_the_month_in_hindi`: Hindi wording, fonts and shaping
- `test_the_pack_reads_its_locale_from_the_report_options`: Hindi wording, fonts and shaping
- `test_a_hindi_share_link_carries_hindi_labels`: Hindi wording, fonts and shaping
- `test_a_share_link_is_english_by_default`: Hindi wording, fonts and shaping
- `test_every_share_label_has_hindi`: Hindi wording, fonts and shaping
- `test_devanagari_is_shaped_when_harfbuzz_is_installed`: Hindi wording, fonts and shaping
- `test_the_pack_readme_is_written_in_the_report_language`: Hindi wording, fonts and shaping
- `test_a_hindi_live_link_url_carries_its_language`: Hindi wording, fonts and shaping
- `test_a_full_pack_summary_builds_shaped_with_harfbuzz`: Hindi wording, fonts and shaping
- `test_words_never_mix_fonts_so_harfbuzz_can_shape_them`: Hindi wording, fonts and shaping

`test_report_pack_units.py`

- `test_the_summary_pdf_parses_and_carries_every_section`: summary layout and helper details
- `test_a_questionnaire_with_many_sections_runs_its_bars_onto_the_next_page`: summary layout and helper details
- `test_an_empty_folder_still_makes_a_summary`: summary layout and helper details
- `test_indic_text_is_drawn_in_its_own_face`: summary layout and helper details
- `test_human_sizes`: summary layout and helper details
- `test_the_pack_streams_in_pieces_rather_than_one_blob`: summary layout and helper details
- `test_disposition_names_and_portal_title`: summary layout and helper details
- `test_transcript_candidates_prefer_the_recording_name`: summary layout and helper details
- `test_section_bars_count_each_state`: summary layout and helper details
- `test_quotes_come_from_the_quotes_helper_when_the_builder_hands_back_a_context`: summary layout and helper details

`test_report_schedules_db.py`

- `test_a_new_schedule_does_not_send_until_its_next_occurrence`: timing and mail detail
- `test_the_queued_mail_carries_the_workbook_and_unsubscribe_header`: timing and mail detail

`test_report_schedules_unit.py`

- `test_the_latest_monday_slot_in_india_is_0230_utc`: time-zone arithmetic variants
- `test_before_the_hour_the_slot_is_last_week`: time-zone arithmetic variants
- `test_the_slot_lands_on_the_local_weekday_not_the_utc_one`: time-zone arithmetic variants
- `test_every_weekday_gives_a_slot_on_that_local_day`: time-zone arithmetic variants
- `test_a_london_slot_follows_summer_time`: time-zone arithmetic variants
- `test_the_next_slot_across_a_clock_change_keeps_the_local_hour`: time-zone arithmetic variants
- `test_the_next_run_of_a_due_schedule_is_now`: time-zone arithmetic variants
- `test_the_schedule_shape`: shape, labels and naming
- `test_labels_name_other_zones`: shape, labels and naming
- `test_options_keep_the_report_choices_and_switches`: shape, labels and naming
- `test_the_file_name_comes_from_the_report_response`: shape, labels and naming
- `test_the_storage_key_sits_under_the_schedule`: shape, labels and naming
- `test_size_words`: shape, labels and naming
- `test_the_attached_mail_points_at_the_view_and_carries_unsubscribe`: mail composition
- `test_a_large_file_is_linked_not_attached`: mail composition
- `test_the_mail_needs_its_token`: mail composition
- `test_the_raw_message_carries_the_workbook`: mail composition

`test_report_thumbnails.py`

- `test_a_portal_thumbnail_is_reused_without_rendering`: caching paths
- `test_a_picture_without_a_thumbnail_gets_one_made_and_cached_for_the_app`: caching paths

`test_report_tool_owners.py`

- `test_a_tool_names_its_head_then_its_links_once_each`: ordering and count display
- `test_the_completeness_sheet_counts_tool_files_for_the_head_and_the_links`: ordering and count display

`test_report_worker.py`

- `test_the_report_routes_never_call_the_builder`: import-graph sweeps
- `test_the_api_side_of_the_queue_never_touches_the_builder`: import-graph sweeps
- `test_the_pack_route_enqueues_a_pack_job`: pack, sweep and lane scheduling details
- `test_the_sweep_removes_files_older_than_a_day`: pack, sweep and lane scheduling details
- `test_the_lane_sends_scheduled_reports_only_when_no_download_waits`: pack, sweep and lane scheduling details

`test_report_xlsx.py`

- `test_every_transcript_segment_has_its_translation_row_right_after`: option and link details covered by test_report_options_matrix
- `test_links_are_durable_portal_urls_and_bulk_banners_name_a_bundle`: option and link details covered by test_report_options_matrix
- `test_links_off_drops_link_columns_and_banners`: option and link details covered by test_report_options_matrix
- `test_answers_original_and_english_keep_only_their_rows`: option and link details covered by test_report_options_matrix
- `test_filtered_rows_follow_the_search`: option and link details covered by test_report_options_matrix
- `test_sheet_choice_keeps_only_the_chosen_sheets`: option and link details covered by test_report_options_matrix
- `test_hindi_report_translates_fixed_text`: formatting, translation and layout
- `test_status_cells_are_coloured_by_conditional_format`: formatting, translation and layout
- `test_print_setup_and_frozen_header`: formatting, translation and layout
- `test_dictionary_describes_every_column_of_every_sheet`: formatting, translation and layout
- `test_thumbnails_go_in_as_pictures_when_asked`: formatting, translation and layout
- `test_cover_charts_become_native_charts`: formatting, translation and layout
- `test_libreoffice_opens_a_large_report_without_repair`: formatting, translation and layout
- `test_links_build_the_documented_portal_routes`: formatting, translation and layout
- `test_a_production_shaped_report_with_no_filter_has_rows_on_every_record_sheet`: formatting, translation and layout
- `test_answers_recorded_as_audio_appear_with_their_english_underneath`: formatting, translation and layout

### Parametrize lists cut down

- `test_report_schedules_unit.py::test_hour_is_checked`: 4 to 3 cases
- `test_report_schedules_unit.py::test_weekday_is_checked`: 6 to 3 cases

### Kept

- `test_data_report_bounds.py`: KEEP 1: the media query never reads transcripts and the sheet prints only what it was handed; KEEP 5: reports queue, refuse a full queue and release it after a failure; 5 of 11 tests kept
- `test_data_report_db.py`: KEEP 2: the xlsx gets every row; 1 of 2 tests kept
- `test_data_report_go.py`: KEEP 1: report links need sign-in and follow the media URL rule; 4 of 7 tests kept
- `test_data_report_go_db.py`: KEEP 1: a viewer without dataset access gets only what they can see; 1 of 2 tests kept
- `test_data_report_options.py`: KEEP 3: report options refuse nonsense with a 422; KEEP 2: the xlsx follows the options; 3 of 10 tests kept
- `test_data_report_paging.py`: KEEP 5: the preview and a search page to the last row; 2 of 4 tests kept
- `test_data_report_parity.py`: KEEP 3: every shared data-report file matches and is listed in both portals; 3 of 4 tests kept
- `test_export_interview_folders.py`: KEEP 2: two sittings get two folders and each sitting's answers land in its own; 2 of 5 tests kept
- `test_manifest_stream.py`: KEEP 2: the streamed manifest is whole, matches the JSON and refuses an unauthorised caller first; KEEP 3: the default response is the JSON object; 4 of 9 tests kept
- `test_report_pack_db.py`: KEEP 1: the report pack holds its parts and is permission checked; 2 of 2 tests kept
- `test_report_pack_hindi.py`: KEEP 2: a shaping failure never breaks the PDF; 1 of 14 tests kept
- `test_report_pack_units.py`: KEEP 2: the pack holds its parts, never wraps a failed workbook, refuses bad options and delivers only after streaming; 4 of 14 tests kept
- `test_report_schedules_db.py`: KEEP 1: schedules send once, follow the owner's current scope and stop when unshared; 9 of 11 tests kept
- `test_report_schedules_unit.py`: KEEP 2: a schedule is due once per slot and never moves back; KEEP 3: weekday, hour and timezone are validated; KEEP 1: unsubscribe tokens are unguessable; KEEP 1: the runner stays off without mail or its switch; 8 of 25 tests kept
- `test_report_share_views_paging.py`: KEEP 5: every view of a share link is reachable; 1 of 1 tests kept
- `test_report_thumbnails.py`: KEEP 1: SVGs are never rendered, caps hold and a busy slot never fails the report; 3 of 5 tests kept
- `test_report_tool_owners.py`: KEEP 2: a tool's files belong to its head and every linked artisan in the export; 1 of 3 tests kept
- `test_report_worker.py`: KEEP 1: reports are built by the worker for their owner only, rechecked and bounded; KEEP 2: failures are reported and free the lane; 9 of 14 tests kept
- `test_report_xlsx.py`: KEEP 2: the workbook is valid, safe, complete, withholds refused words and keeps secrets out; 8 of 24 tests kept

## Badges, designer roster, inspectors, oversight, census, usage and digests

4 files and 61 tests before; 4 files and 26 tests after.

### Deleted tests

`test_badges.py`

- `test_an_entitled_caller_gets_every_member_this_portal_has`: allowed path
- `test_the_answer_is_held_for_the_ttl_and_fresh_bypasses_and_refreshes_it`: cache lifetime and invalidation details
- `test_marking_notices_read_drops_only_the_callers_held_answer`: cache lifetime and invalidation details
- `test_saving_preferences_drops_the_callers_held_answer`: cache lifetime and invalidation details

`test_public_census.py`

- `test_every_record_type_is_counted_exactly_once`: count and date details
- `test_the_census_counts_every_row_held_not_only_the_approved_ones`: count and date details
- `test_the_census_is_mounted_at_the_public_path_the_cdn_rule_would_be_scoped_to`: count and date details
- `test_the_only_strings_in_the_census_are_the_two_as_of_stamps`: count and date details
- `test_the_printed_date_is_the_day_the_stamped_instant_actually_falls_on`: count and date details
- `test_the_eight_counts_go_out_together_not_one_cross_region_trip_at_a_time`: caching and batching
- `test_a_burst_of_twenty_requests_costs_one_round_of_counts_not_twenty`: caching and batching
- `test_bursts_on_two_different_event_loops_both_work`: caching and batching
- `test_a_second_request_inside_the_ttl_reads_nothing`: caching and batching
- `test_the_census_is_recounted_once_it_expires`: caching and batching
- `test_an_empty_corpus_is_distinguishable_from_a_database_that_would_not_answer`: degradation variants
- `test_an_unreachable_database_does_not_500_the_landing_page`: degradation variants
- `test_an_uncountable_census_carries_no_as_of_date`: degradation variants
- `test_a_failure_after_a_good_count_serves_the_last_figures_and_admits_they_are_stale`: degradation variants
- `test_a_failed_count_is_not_retried_by_every_arriving_request`: degradation variants
- `test_no_cache_is_told_to_hold_a_copy_longer_than_this_process_considers_one_current`: degradation variants
- `test_a_degraded_answer_earns_a_shorter_cache_life_never_a_longer_one`: degradation variants

`test_weekly_digest_db.py`

- `test_with_mail_off_the_notice_still_goes`: mail-off, empty-week and count variants
- `test_an_empty_week_sends_nothing`: mail-off, empty-week and count variants
- `test_districts_documented_counts_distinct_approved_pairs`: mail-off, empty-week and count variants

`test_weekly_digest_unit.py`

- `test_sunday_late_utc_is_already_monday_in_india`: window arithmetic and content details
- `test_the_send_window_is_monday_from_eight_to_midnight_ist`: window arithmetic and content details
- `test_this_week_is_the_seven_days_before_monday_eight_ist`: window arithmetic and content details
- `test_who_gets_a_summary`: window arithmetic and content details
- `test_the_subject_names_overdue_only_when_there_is_some`: window arithmetic and content details
- `test_the_plain_text_says_what_the_html_says`: window arithmetic and content details
- `test_a_percentage_coverage_reads_as_a_percentage`: window arithmetic and content details
- `test_the_page_leaves_out_empty_lines_and_foreign_links`: window arithmetic and content details
- `test_the_android_line_carries_all_four_figures`: window arithmetic and content details
- `test_outside_the_window_and_with_the_kill_switch_off_nothing_is_read`: window arithmetic and content details
- `test_inside_the_window_the_check_runs_at_most_every_ten_minutes`: window arithmetic and content details

### Kept

- `test_badges.py`: KEEP 1: badges need a signed-in caller, never leak across callers or roles, and honour password holds; KEEP 3: each badge member is its old body when its guard admits the caller; 6 of 10 tests kept
- `test_public_census.py`: KEEP 1: the public census needs no token and can carry no name, id or new field; KEEP 1: the public figure is the approved one; KEEP 2: a failing count is withheld, never published as zero or stale; 8 of 25 tests kept
- `test_weekly_digest_db.py`: KEEP 1: digests go once to the eligible, honour opt-outs and scope, and are owner-only; KEEP 2: old summaries are purged; 9 of 12 tests kept
- `test_weekly_digest_unit.py`: KEEP 1: every value is escaped and there is no image or tracking; KEEP 2: a summary that wrote nothing stays pending; 3 of 14 tests kept

## Stages, custom sections, ratings, reviews, tasks and workshop scope

17 files and 190 tests before; 17 files and 71 tests after.

### Deleted tests

`test_blank_names_derived_api.py`

- `test_a_typed_artisan_name_is_kept_when_the_craft_name_is_blank`: name derivation variants
- `test_a_missing_place_comes_from_the_artisan_location_when_the_artisan_has_none`: name derivation variants
- `test_clearing_remarks_on_patch_still_clears_them`: remark clear, covered by test_request_validation_errors

`test_location_stated_address.py`

- `test_a_complete_create_passes`: allowed paths
- `test_the_pincode_is_still_not_demanded`: allowed paths
- `test_an_update_may_omit_the_stated_address_for_ever`: allowed paths
- `test_an_update_that_mentions_no_location_at_all_is_fine`: allowed paths
- `test_a_geocoder_spelling_of_the_district_resolves`: resolution variants
- `test_a_state_alias_still_scopes_its_district`: resolution variants
- `test_the_subject_pin_is_a_pair_or_nothing`: resolution variants
- `test_the_subject_pin_and_the_fix_can_be_1500_km_apart`: resolution variants

`test_review_access_and_status.py`

- `test_a_reviewer_may_comment_without_asking_for_a_grant_and_the_owner_hears`: notification paths
- `test_asking_for_access_and_deciding_it_each_notify_the_other_side`: notification paths
- `test_the_dashboard_counts_pending_processes_and_what_was_sent_back`: dashboard and filter details
- `test_a_task_lists_its_records_waiting_for_review_and_the_queue_filter`: dashboard and filter details
- `test_a_task_of_every_kind_still_names_its_kinds_so_the_queue_leaves_workshops_out`: dashboard and filter details
- `test_one_request_answers_every_card_with_what_the_single_task_route_says`: dashboard and filter details
- `test_the_dataset_filter_narrows_by_status_and_leaves_crafts_whole`: dashboard and filter details
- `test_the_csv_export_asks_for_a_status_only_when_told`: dashboard and filter details

`test_review_feedback_loop.py`

- `test_the_reasons_are_served_with_which_ones_send_a_record_back`: listing, bulk and count details
- `test_bulk_approval_reports_each_record_and_mails_once`: listing, bulk and count details
- `test_bulk_approval_needs_at_least_one_record`: listing, bulk and count details
- `test_the_uploader_sees_what_was_sent_back_with_the_note`: listing, bulk and count details
- `test_the_sent_back_counts_are_true_totals_past_the_list_cap`: listing, bulk and count details

`test_review_media_cascade.py`

- `test_every_parent_with_files_carries_them`: cascade variants
- `test_sending_a_record_back_moves_no_file`: cascade variants
- `test_a_pending_file_can_be_rejected_alone_before_its_record_is_decided`: cascade variants
- `test_the_queue_says_how_many_files_go_with_each_approval`: count display
- `test_the_paged_queue_carries_the_count`: count display
- `test_the_record_page_learns_the_count_and_which_files_it_may_reject`: count display
- `test_bulk_approval_reports_the_files_it_approved`: count display
- `test_the_backfill_dry_run_counts_per_type_and_writes_nothing`: backfill variants
- `test_the_backfill_leaves_files_uploaded_after_the_approval_for_review`: backfill variants
- `test_a_file_with_no_upload_time_is_left_for_review`: backfill variants

`test_review_notices.py`

- `test_a_send_back_reaches_the_creator_with_the_note_and_the_reason`: notice routing and wording
- `test_rejected_and_approved_each_have_their_own_e_mail`: notice routing and wording
- `test_a_pending_or_unknown_status_sends_nothing`: notice routing and wording
- `test_a_bulk_approval_is_one_e_mail_per_creator`: notice routing and wording
- `test_a_comment_reaches_the_owner_not_the_author`: notice routing and wording
- `test_data_access_request_and_decision_go_to_the_other_side`: notice routing and wording
- `test_a_workshop_request_reaches_every_admin_and_the_answer_reaches_the_asker`: notice routing and wording
- `test_a_reason_with_no_note_of_its_own_is_said_once`: notice routing and wording
- `test_a_file_decision_opens_the_media_page_never_a_missing_route`: notice routing and wording

`test_review_pending_paging.py`

- `test_a_page_is_the_longest_waiting_rows_across_types_with_the_true_total`: ordering and filter details
- `test_newest_first_is_still_available`: ordering and filter details
- `test_a_page_reads_one_page_of_keys_and_then_only_those_rows`: ordering and filter details
- `test_without_page_the_old_shape_is_unchanged_and_says_it_is_whole`: ordering and filter details
- `test_without_page_a_type_that_hits_the_take_is_reported_as_truncated`: ordering and filter details
- `test_the_filters_reach_the_query`: ordering and filter details
- `test_a_resubmitted_record_carries_what_it_was_sent_back_with`: ordering and filter details
- `test_the_artisan_filter_reaches_the_queue`: ordering and filter details

`test_task_review.py`

- `test_the_status_sets_say_what_each_one_is_for`: status vocabulary and list details
- `test_every_status_has_a_label_and_the_count_keys_cover_every_status`: status vocabulary and list details
- `test_a_submitted_task_is_still_on_the_assignees_list`: status vocabulary and list details
- `test_work_submitted_on_time_and_reviewed_late_is_not_overdue`: status vocabulary and list details
- `test_approving_does_not_restamp_the_moment_the_work_was_finished`: status vocabulary and list details
- `test_submitting_a_quota_task_fills_the_reported_figure`: status vocabulary and list details
- `test_submitted_is_an_accepted_status_value_on_the_wire`: status vocabulary and list details
- `test_the_assignees_list_can_ask_for_all_three_outstanding_statuses_at_once`: status vocabulary and list details
- `test_asking_for_one_status_and_for_outstanding_at_once_is_refused`: status vocabulary and list details
- `test_the_summary_route_is_not_swallowed_by_the_task_id_route`: status vocabulary and list details
- `test_the_summary_counts_remaining_review_and_approved_separately`: summary details
- `test_the_summary_bar_ignores_withdrawn_work_and_credits_submitted_work`: summary details
- `test_the_summary_separates_overdue_from_next_due`: summary details
- `test_the_summary_is_always_about_the_caller`: summary details
- `test_a_sections_task_for_named_artisans_targets_the_pairs`: progress derivation details
- `test_a_sections_task_for_every_artisan_targets_the_workshop_roster`: progress derivation details
- `test_a_mixed_task_with_an_open_ended_record_half_still_has_no_overall_target`: progress derivation details
- `test_an_all_artisan_section_task_counts_pairs_and_climbs_per_artisan`: progress derivation details
- `test_without_a_workshop_an_all_artisan_section_task_keeps_the_old_unit`: progress derivation details
- `test_answers_that_name_no_artisan_are_reported_rather_than_silently_lost`: progress derivation details
- `test_a_record_type_task_advances_without_anybody_typing_a_number`: progress derivation details
- `test_the_progress_precedence_is_pinned_end_to_end`: progress derivation details
- `test_an_open_ended_derived_count_reports_the_number_without_a_percentage`: progress derivation details

`test_workshop_auto_map.py`

- `test_the_night_starts_at_two_local_and_not_before`: timing and display details
- `test_it_is_due_once_per_night`: timing and display details
- `test_the_admin_button_still_files_every_resolved_row`: timing and display details
- `test_the_payload_leads_with_what_needs_a_person`: timing and display details
- `test_the_card_reads_the_jobs_state_and_an_admin_can_switch_it`: timing and display details

`test_workshop_can_record.py`

- `test_an_admin_may_record_everywhere_without_a_query`: allowed and empty paths
- `test_an_empty_page_asks_nothing`: allowed and empty paths

`test_workshop_inference.py`

- `test_a_workshop_with_only_the_legacy_date_covers_that_whole_day`: window and ladder details
- `test_startdate_is_preferred_over_the_legacy_date`: window and ladder details
- `test_an_end_date_at_midnight_still_covers_its_whole_day`: window and ladder details
- `test_a_single_day_workshop_has_a_window_at_all`: window and ladder details
- `test_the_last_millisecond_end_the_web_form_sends_does_not_leak_into_the_next_day`: window and ladder details
- `test_an_end_before_the_start_is_read_as_a_single_day_not_reversed`: window and ladder details
- `test_a_naive_stamp_does_not_raise_when_compared_with_an_aware_window`: window and ladder details
- `test_windows_containing_reports_every_overlapping_workshop`: window and ladder details
- `test_the_first_rung_with_evidence_decides`: window and ladder details
- `test_a_rung_with_no_evidence_falls_through_to_the_next`: window and ladder details
- `test_repeated_evidence_for_one_workshop_is_not_ambiguous`: window and ladder details
- `test_distinct_drops_blanks_and_keeps_first_seen_order`: window and ladder details
- `test_recordedat_beats_createdat_because_it_is_when_the_work_happened`: window and ladder details
- `test_a_missing_stamp_falls_through_to_the_next_column`: window and ladder details
- `test_title_falls_back_rather_than_rendering_an_empty_row`: window and ladder details
- `test_the_live_interviews_resolve_by_artisan_consensus`: window and ladder details
- `test_the_one_artisan_less_interview_resolves_by_its_date`: window and ladder details

`test_workshop_scope.py`

- `test_both_spellings_clients_build_are_accepted`: clause building details
- `test_ids_are_deduplicated_in_first_seen_order`: clause building details
- `test_the_unassigned_sentinel_is_split_out_rather_than_treated_as_an_id`: clause building details
- `test_a_foreign_key_table_filters_on_workshop_id`: clause building details
- `test_the_workshop_table_filters_on_its_own_primary_key`: clause building details
- `test_unassigned_widens_a_foreign_key_table_and_empties_the_workshop_table`: clause building details
- `test_a_single_branch_is_written_flat_rather_than_as_a_one_armed_or`: clause building details
- `test_no_workshop_scope_leaves_every_bucket_untouched`: clause building details
- `test_the_scope_reaches_every_bucket_with_the_right_column`: clause building details
- `test_the_scope_composes_with_the_workshop_date_range`: clause building details
- `test_the_scope_composes_with_every_other_filter_at_once`: clause building details

`test_workshop_type_vocabulary.py`

- `test_the_vocabulary_is_the_two_tokens_the_enum_declares`: vocabulary details
- `test_a_workshop_created_without_a_kind_is_an_ordinary_one`: vocabulary details
- `test_a_known_kind_reaches_the_query_as_an_equality_filter`: vocabulary details

`test_workshop_window.py`

- `test_a_workshop_opening_this_morning_is_in_window_at_five_past_midnight_ist`: IST day arithmetic
- `test_the_last_five_and_a_half_hours_of_an_ist_day_still_belong_to_that_day`: IST day arithmetic
- `test_not_started_in_window_and_over_are_three_distinguishable_answers`: IST day arithmetic
- `test_both_boundary_days_belong_to_the_workshop_in_full`: IST day arithmetic
- `test_an_end_stored_at_midnight_keeps_its_last_day_too`: IST day arithmetic
- `test_a_day_stamped_with_an_ist_offset_is_the_same_day_as_one_stamped_utc`: IST day arithmetic
- `test_the_stamp_records_the_window_verdict_the_gate_was_taken_from`: IST day arithmetic

### Parametrize lists cut down

- `test_review_pending_paging.py::test_out_of_range_paging_is_refused`: 5 to 3 cases

### Kept

- `test_blank_names_derived_api.py`: KEEP 3: the shipped Android tool body saves and a nameless tool is a readable 422; KEEP 1: validation logs the path and not the value; 3 of 6 tests kept
- `test_location_stated_address.py`: KEEP 3: creates need a state, district and location; updates may not empty a stored location; KEEP 2: districts are judged in their state and the subject pin is never derived; 6 of 14 tests kept
- `test_review_access_and_status.py`: KEEP 1: peers without a grant must ask and cannot read edit history; KEEP 1: the data page scope carries the status to records and media; 3 of 11 tests kept
- `test_review_feedback_loop.py`: KEEP 2: reasons send back or reject, old clients still reject, late files wait; KEEP 1: decisions are visible only to creators and reviewers; files obey the ladder; 7 of 12 tests kept
- `test_review_media_cascade.py`: KEEP 2: approving a record cascades only to its pending files, atomically, under the ladder; KEEP 2: review decisions take an idempotency key; KEEP 2: the backfill is idempotent; 10 of 20 tests kept
- `test_review_media_cascade_sql_db.py`: KEEP 2: an approval commits with its files or rolls all back; 1 of 1 tests kept
- `test_review_notices.py`: KEEP 1: no notice about your own review, opt-outs hold, values are escaped, paths stay inside the app; 3 of 12 tests kept
- `test_review_pending_paging.py`: KEEP 1: paging is bounded and parameterised; KEEP 1: a reviewer with nobody below them gets nothing; 5 of 13 tests kept
- `test_review_pending_sql_db.py`: KEEP 1: the review key query runs with every filter on a real database; 1 of 1 tests kept
- `test_task_review.py`: KEEP 1: task submission, approval and send-back stay within authority; KEEP 2: a task with no measurable scope never derives a zero; 9 of 32 tests kept
- `test_workshop_auto_map.py`: KEEP 2: the nightly filing files only settled rows, once, only when on, and only admins switch it; KEEP 1: switching filing off never stops the snapshot scrub; 5 of 10 tests kept
- `test_workshop_can_record.py`: KEEP 1: the recordable flag matches the write gate; 2 of 4 tests kept
- `test_workshop_create_date.py`: KEEP 3: a create needs a date; 2 of 2 tests kept
- `test_workshop_inference.py`: KEEP 2: inference never guesses: undated, ambiguous and late records stay unmapped; 4 of 21 tests kept
- `test_workshop_scope.py`: KEEP 2: no scope means every workshop and an impossible selection is never dropped; KEEP 1: the scope composes with search rather than replacing it; 3 of 14 tests kept
- `test_workshop_type_vocabulary.py`: KEEP 3: an unknown workshop kind is refused by the bodies and the list filter; KEEP 2: a correction without a kind keeps the stored one; 3 of 6 tests kept
- `test_workshop_window.py`: KEEP 1: the window gate applies to early and late submissions, never to undated workshops or admins; KEEP 3: the payload gains no key; 4 of 11 tests kept

## Record writes, replay, preconditions, completeness and reference carry

8 files and 83 tests before; 8 files and 37 tests after.

### Deleted tests

`test_record_client_key_replay.py`

- `test_an_absent_key_costs_not_even_a_read`: lookup internals and allowed variants
- `test_an_empty_string_is_treated_as_absent`: lookup internals and allowed variants
- `test_a_replay_with_no_steps_in_the_payload_writes_nothing`: lookup internals and allowed variants
- `test_the_four_create_schemas_accept_a_key_and_default_it_to_none`: lookup internals and allowed variants
- `test_the_key_is_never_attributed_to_the_researcher_as_a_field_they_filled_in`: lookup internals and allowed variants

`test_record_completeness.py`

- `test_extra_vectors`: rule meta checks and endpoint details
- `test_percent_rounds_down_as_both_portals_and_their_clients_do`: rule meta checks and endpoint details
- `test_required_items_come_first_then_file_order`: rule meta checks and endpoint details
- `test_required_on_a_kind_without_required_rules_matches_nothing`: rule meta checks and endpoint details
- `test_a_rejected_image_is_not_a_photo_in_either_half`: rule meta checks and endpoint details
- `test_add_filter_joins_the_and_list_and_never_replaces_it`: rule meta checks and endpoint details
- `test_every_required_rule_is_something_the_artisan_form_already_refuses`: rule meta checks and endpoint details
- `test_no_rule_names_prose_personal_or_missing_columns`: rule meta checks and endpoint details
- `test_relation_clauses_name_real_relations`: rule meta checks and endpoint details
- `test_attach_counts_from_a_loaded_relation_without_a_query`: rule meta checks and endpoint details
- `test_every_copy_is_the_shared_file`: rule meta checks and endpoint details
- `test_an_artisan_missing_craft_start_date_is_listed_under_required`: rule meta checks and endpoint details
- `test_a_rejected_image_does_not_count_as_a_photo`: rule meta checks and endpoint details
- `test_completeness_rides_on_get_post_and_patch`: rule meta checks and endpoint details
- `test_every_list_route_takes_the_filter_and_refuses_a_bad_value`: rule meta checks and endpoint details
- `test_the_rules_endpoint_answers_304_on_a_matching_etag`: rule meta checks and endpoint details
- `test_counts_for_issues_one_query_per_source_for_a_page_of_100`: query count, performance

`test_record_filters.py`

- `test_resolve_types_accepts_both_spellings_clients_use`: filter parsing variants
- `test_resolve_types_refuses_a_name_it_does_not_know`: filter parsing variants
- `test_every_bucket_is_returned_even_when_no_filter_touches_it`: filter parsing variants
- `test_reading_the_repository_is_open_to_every_rank`: filter parsing variants
- `test_a_free_text_query_is_the_only_thing_a_plain_search_adds`: filter parsing variants
- `test_place_reaches_the_buckets_that_have_the_column_and_no_others`: filter parsing variants
- `test_filters_compose_rather_than_replace_one_another`: filter parsing variants
- `test_the_workshop_date_range_falls_back_to_the_legacy_column`: filter parsing variants
- `test_artisans_are_inside_the_date_range_too`: filter parsing variants
- `test_a_nul_byte_in_the_query_is_stripped_not_rejected`: filter parsing variants

`test_record_number_bounds.py`

- `test_the_sweep_covers_every_measurement_and_price_on_both_models`: sweep meta check and variants
- `test_a_negative_tool_measurement_is_refused_by_name`: sweep meta check and variants
- `test_zero_and_omission_are_still_accepted_on_a_product`: sweep meta check and variants
- `test_zero_and_omission_are_still_accepted_on_a_tool`: sweep meta check and variants

`test_record_patch_clearing.py`

- `test_the_record_patch_dumps_with_exclude_unset`: dump and declaration meta checks
- `test_the_record_routes_do_not_share_one_clearable_list`: dump and declaration meta checks
- `test_every_nullable_column_a_client_can_send_is_either_clearable_or_exempt`: dump and declaration meta checks
- `test_the_new_columns_are_not_silently_title_cased`: dump and declaration meta checks

`test_record_update_precondition.py`

- `test_all_five_wired_update_schemas_accept_the_precondition_and_default_it_to_absent`: parsing and tolerance variants
- `test_the_precondition_is_popped_out_of_the_body_before_anything_reads_it`: parsing and tolerance variants
- `test_none_passes_and_that_is_the_whole_compatibility_story`: parsing and tolerance variants
- `test_a_matching_precondition_within_the_tolerance_passes`: parsing and tolerance variants
- `test_a_naive_datetime_is_read_as_utc_rather_than_refused`: parsing and tolerance variants
- `test_crafts_is_named_here_as_the_route_this_workstream_could_not_reach`: parsing and tolerance variants

### Kept

- `test_record_client_key_replay.py`: KEEP 2: a replayed create answers the stored row, never another account's, and repairs partial writes; KEEP 3: update schemas refuse a client key; 8 of 13 tests kept
- `test_record_completeness.py`: KEEP 3: the shared completeness vectors hold, bad modes are refused, the sibling carries the same rules; KEEP 2: the filter and Postgres agree with the meter; KEEP 1: the block carries names, never values, even for masked viewers; KEEP 1: a failing count never fails the answer; the rules need sign-in; 9 of 26 tests kept
- `test_record_edit_routes_db.py`: KEEP 1: view, contribute and edit access on interview writes against a real database; 6 of 6 tests kept
- `test_record_filters.py`: KEEP 1: the download predicate narrows below professor and mine means mine; 2 of 12 tests kept
- `test_record_number_bounds.py`: KEEP 3: negative measurements are refused on create and update; 2 of 6 tests kept
- `test_record_patch_clearing.py`: KEEP 2: explicit nulls clear, unsent keys are untouched, non-authors cannot clear, parents are protected; 5 of 9 tests kept
- `test_record_rich_text_cell.py`: KEEP 2: rich text exports as plain prose; 2 of 2 tests kept
- `test_record_update_precondition.py`: KEEP 2: a stale precondition is refused; KEEP 2: every update route checks before writing and takes the key out of the body; 3 of 9 tests kept

## Vocabularies, provenance, ledger, measurements, rich text and tool links

9 files and 185 tests before; 9 files and 58 tests after.

### Deleted tests

`test_measurement_marker_box_map.py`

- `test_the_web_form_hands_the_comparison_every_dimension_box`: source-text checks of web and Android forms
- `test_the_android_form_hands_the_comparison_every_dimension_box`: source-text checks of web and Android forms
- `test_the_tool_forms_map_height_inches_to_the_inches_box_and_never_to_the_unit_less_one`: source-text checks of web and Android forms
- `test_the_product_forms_map_height_inches_at_their_height_state_which_is_the_inches_one`: source-text checks of web and Android forms

`test_measurement_provenance.py`

- `test_the_four_methods_and_nothing_else`: vocabulary and marker helpers
- `test_only_an_irreproducible_reading_needs_a_person_to_accept_it`: vocabulary and marker helpers
- `test_reproducibility_is_three_valued_and_typed_is_the_third`: vocabulary and marker helpers
- `test_the_honest_unknown_is_one_word_and_the_member_spells_it_the_same`: vocabulary and marker helpers
- `test_a_method_marker_may_only_name_a_dimension_column`: vocabulary and marker helpers
- `test_the_unit_less_legacy_height_may_never_carry_a_marker`: vocabulary and marker helpers
- `test_the_geometry_techniques_are_the_two_the_clients_can_actually_produce`: vocabulary and marker helpers
- `test_a_confidence_the_model_gave_travels`: vocabulary and marker helpers
- `test_a_confidence_the_model_did_not_give_stays_missing`: vocabulary and marker helpers
- `test_a_number_the_model_wrote_as_a_string_is_still_a_number`: vocabulary and marker helpers
- `test_the_confidence_is_never_labelled_calibrated`: vocabulary and marker helpers
- `test_a_marker_nobody_can_read_is_unrecorded_and_never_typed`: vocabulary and marker helpers
- `test_a_marker_that_names_a_method_is_taken_at_its_word`: vocabulary and marker helpers
- `test_a_vision_marker_round_trips_through_the_wire_unchanged`: vocabulary and marker helpers
- `test_the_provider_and_the_marker_spell_the_confidence_differently_on_purpose`: vocabulary and marker helpers
- `test_only_a_technique_the_geometry_actually_has_is_recorded`: vocabulary and marker helpers
- `test_a_stamp_always_states_a_method_and_omits_what_it_does_not_know`: vocabulary and marker helpers
- `test_a_caller_with_nothing_to_say_has_to_say_unrecorded_deliberately`: vocabulary and marker helpers
- `test_a_marker_naming_something_that_is_not_a_dimension_is_dropped_in_silence`: reader request and response details
- `test_a_save_that_touches_no_dimension_gets_no_stamps`: reader request and response details
- `test_the_marker_body_key_is_the_one_both_halves_name`: reader request and response details
- `test_a_grid_reading_says_what_produced_it`: reader request and response details
- `test_the_value_is_still_exactly_where_every_shipped_client_reads_it`: reader request and response details
- `test_a_model_that_reported_no_confidence_reports_none`: reader request and response details
- `test_prose_instead_of_json_still_carries_its_provenance`: reader request and response details
- `test_an_unconfigured_server_still_names_the_model_it_would_have_used`: reader request and response details
- `test_a_provider_that_answered_and_failed_still_says_which_model_answered`: reader request and response details
- `test_the_response_is_json_serialisable_exactly_as_the_clients_will_receive_it`: reader request and response details
- `test_a_researcher_reaches_the_reader_and_gets_the_provenance_with_the_number`: reader request and response details
- `test_a_model_reading_is_stored_as_a_model_reading_beside_the_person_who_accepted_it`: reader request and response details
- `test_the_skip_set_entry_for_the_marker_is_redundancy_and_no_behaviour_can_observe_it`: stamping variants
- `test_a_dimension_nobody_declared_a_method_for_says_so_in_that_word`: stamping variants
- `test_a_trailing_zero_is_not_a_change_and_therefore_not_a_downgrade`: stamping variants
- `test_a_malformed_marker_is_unrecorded_and_never_typed_in_the_record_too`: stamping variants
- `test_a_marker_naming_a_column_the_save_is_not_writing_stamps_nothing`: stamping variants
- `test_the_marker_is_not_logged_as_an_edit_somebody_made`: stamping variants
- `test_the_schemas_accept_the_marker_the_endpoint_hands_out`: stamping variants
- `test_a_save_that_does_not_use_the_feature_sends_exactly_what_it_sent_before`: stamping variants
- `test_an_explicit_null_is_read_as_absence_by_this_server_even_though_clients_must_not_send_one`: stamping variants
- `test_a_photo_geometry_technique_this_server_does_not_know_is_refused`: validator variants
- `test_a_technique_on_a_reading_that_has_no_geometry_is_refused`: validator variants
- `test_a_marker_key_a_newer_server_added_is_ignored_rather_than_refused`: validator variants
- `test_the_two_shape_failures_belong_to_the_annotation_and_not_to_this_validator`: validator variants
- `test_all_four_bodies_refuse_and_not_only_the_update_pair`: validator variants
- `test_every_refusal_names_the_key_the_value_and_what_to_send_instead`: validator variants
- `test_an_accepted_photo_geometry_reading_on_a_tool_height_round_trips`: variants and wiring
- `test_the_queued_writer_still_fills_a_dimension_with_nobody_in_the_room`: variants and wiring
- `test_nothing_in_this_module_can_write_read_or_wait_for_anything`: variants and wiring
- `test_the_geometry_path_needs_no_server_to_state_its_method`: variants and wiring

`test_spoken_language.py`

- `test_mixed_and_automatic_send_no_language_to_scribe`: language parsing and bookkeeping details
- `test_a_choice_is_read_from_names_and_codes_and_anything_else_is_automatic`: language parsing and bookkeeping details
- `test_a_new_language_misses_the_cache_and_automatic_keeps_the_old_key`: language parsing and bookkeeping details
- `test_scribes_language_probability_is_kept`: language parsing and bookkeeping details
- `test_the_client_list_is_the_servers_list`: language parsing and bookkeeping details
- `test_retranscribe_stores_the_choice_and_queues_a_new_run`: language parsing and bookkeeping details
- `test_each_version_remembers_what_it_was_asked_for_and_how_sure_scribe_was`: language parsing and bookkeeping details
- `test_the_suggestion_prefers_the_artisan_then_the_researcher`: language parsing and bookkeeping details

`test_standard_values.py`

- `test_codes_are_unique_and_no_spelling_means_two_entries`: vocabulary and display details
- `test_bengali_is_the_standard_spelling_and_codes_are_standard`: vocabulary and display details
- `test_the_tradition_codes_are_the_prisma_enum`: vocabulary and display details
- `test_the_tradition_list_is_the_owners_three_and_the_retired_codes_read_as_them`: vocabulary and display details
- `test_the_web_copy_is_the_same_bytes`: vocabulary and display details
- `test_the_display_shape`: vocabulary and display details
- `test_apply_phone_splits_an_old_build_value_and_a_new_build_pair`: vocabulary and display details
- `test_apply_phone_takes_a_code_change_alone`: vocabulary and display details
- `test_apply_gender_tool_and_interview_values`: vocabulary and display details
- `test_catalogue_serves_the_lists_without_aliases`: vocabulary and display details
- `test_records_print_the_phone_with_its_code`: vocabulary and display details
- `test_the_script_is_dry_by_default_and_reports_every_unmappable_value`: vocabulary and display details

`test_tool_artisan_surfaces_db.py`

- `test_the_unified_search_document_names_and_files_a_tool_under_every_artisan_head_first`: search and browse variants
- `test_a_browse_row_and_its_search_name_every_artisan_of_the_tool`: search and browse variants
- `test_the_tool_artisans_list_leads_with_the_head_once`: search and browse variants
- `test_search_tool_results_carry_every_link_head_first`: search and browse variants

`test_tool_craft_links.py`

- `test_absent_and_empty_stay_distinguishable_through_the_dump`: link helper and allowed variants
- `test_the_id_list_is_cleaned_without_ever_being_reordered`: link helper and allowed variants
- `test_the_derived_craft_name_overrides_whatever_the_body_typed`: link helper and allowed variants
- `test_an_absent_list_writes_no_links_and_leaves_the_typed_columns_alone`: link helper and allowed variants
- `test_an_empty_list_on_a_create_writes_no_links_and_derives_nothing`: link helper and allowed variants
- `test_the_artisan_list_fills_the_id_and_never_the_name_or_the_place`: link helper and allowed variants
- `test_a_creator_may_link_any_artisan_because_they_own_the_row_they_are_creating`: link helper and allowed variants
- `test_an_empty_relation_is_still_fillable_by_an_ordinary_contributor`: link helper and allowed variants
- `test_an_unchanged_link_list_is_not_a_change_and_is_not_refused`: link helper and allowed variants
- `test_a_reordered_list_is_refused_by_the_guard_that_owns_what_changed`: link helper and allowed variants
- `test_the_relation_guard_is_raised_above_both_writes`: link helper and allowed variants
- `test_the_route_asks_for_the_edit_privilege_once_and_hands_it_on`: link helper and allowed variants
- `test_a_privileged_editor_pays_for_no_count_they_cannot_be_refused_by`: link helper and allowed variants
- `test_re_sending_an_already_linked_foreign_artisan_is_not_an_assignment`: link helper and allowed variants
- `test_the_link_gate_is_the_same_function_guard_record_edit_asks`: link helper and allowed variants
- `test_the_tool_relations_carry_the_craft_links_with_their_craft`: ordering details
- `test_craft_links_come_back_in_the_order_the_craft_name_records`: ordering details
- `test_a_link_the_craft_name_does_not_mention_is_appended_oldest_first`: ordering details
- `test_the_ordering_survives_every_shape_a_tool_can_actually_have`: ordering details
- `test_a_craft_selection_that_overflows_one_name_is_still_saveable`: ordering details
- `test_what_the_route_can_derive_and_what_the_schemas_accept_are_one_number`: ordering details
- `test_artisan_links_lead_with_the_one_the_artisan_id_column_names`: ordering details
- `test_the_rest_of_the_artisan_links_are_oldest_first_then_by_id`: ordering details
- `test_the_artisan_ordering_survives_every_shape_a_tool_can_actually_have`: ordering details
- `test_both_link_lists_are_ordered_on_every_read_path`: ordering details
- `test_the_assigned_artisans_endpoint_has_a_total_order`: ordering details
- `test_reading_a_tool_back_and_saving_it_unchanged_keeps_its_artisan`: ordering details
- `test_the_plural_craft_scope_accepts_both_spellings_a_client_builds`: scope filter parsing
- `test_the_plural_craft_scope_has_no_unassigned_sentinel`: scope filter parsing
- `test_the_plural_craft_filter_never_overwrites_the_singular_one`: scope filter parsing
- `test_the_migration_and_the_prisma_model_describe_the_same_table`: schema mirror and backfill variants
- `test_the_join_table_mirrors_the_artisan_one_column_for_column`: schema mirror and backfill variants
- `test_both_back_relations_are_declared_and_named_after_the_existing_one`: schema mirror and backfill variants
- `test_the_artisan_backfill_gives_every_tool_its_own_artisan_a_link_row`: schema mirror and backfill variants
- `test_the_artisan_backfill_changes_no_structure_at_all`: schema mirror and backfill variants

`test_tool_height_columns.py`

- `test_the_dimensions_cell_prints_three_numbers`: sheet layout
- `test_the_tool_sheet_has_exactly_one_height_column`: sheet layout
- `test_a_tool_with_no_inches_height_still_prints_the_two_it_has`: sheet layout
- `test_both_tool_forms_now_write_the_measured_height_into_the_inches_column`: source-text check of the forms

`test_tool_multi_scope_db.py`

- `test_a_tool_filed_at_a_workshop_none_of_its_artisans_belong_to_still_shows_there`: filter variants
- `test_selecting_one_artisan_includes_its_shared_tool_everywhere_it_is_filtered`: filter variants
- `test_an_artisan_and_workshop_filter_combination_narrows_both_ways`: filter variants
- `test_a_workshop_report_costs_the_same_statements_for_one_shared_tool_or_six`: statement counts, performance

`test_tool_scope_vectors.py`

- `test_the_tool_sheet_names_every_artisan_and_workshop`: clause and index details
- `test_the_link_tables_are_matched_as_well_as_the_scalar_columns`: clause and index details
- `test_the_workshop_clause_reaches_through_both_artisan_paths`: clause and index details
- `test_an_empty_selection_matches_nothing`: clause and index details
- `test_the_browser_clause_admits_a_members_tool_from_any_workshop`: clause and index details
- `test_the_search_index_takes_every_workshop_the_titles_name`: clause and index details
- `test_the_search_index_reads_the_scalar_workshop_columns_too`: clause and index details

### Parametrize lists cut down

- `test_measurement_marker_box_map.py::test_no_map_names_a_column_the_server_would_refuse`: 4 to 3 cases

### Kept

- `test_measurement_marker_box_map.py`: KEEP 3: no measurement map names a column the server would refuse; 1 of 5 tests kept
- `test_measurement_provenance.py`: KEEP 2: confidences are never clamped, invented or forged, and provenance cannot be edited after the fact; KEEP 2: every touched dimension states its method, untouched ones keep theirs, overtyping makes it the person's; KEEP 1: the reader writes nothing; KEEP 2: the marker never reaches the database as a column; KEEP 3: bad method, technique and confidence markers are refused; KEEP 2: the create route carries the marker to the stamp; 17 of 66 tests kept
- `test_spoken_language.py`: KEEP 5: the chosen language is sent and used for the recording; KEEP 2: retranscribing keeps the old version; 3 of 11 tests kept
- `test_standard_values.py`: KEEP 3: the shared standard value vectors; KEEP 2: phone writes refuse bad numbers, keep legacy values and clear together; KEEP 2: every write route applies the standard values; KEEP 3: the shared files match their digest and the sibling; KEEP 2: the script never touches updatedAt; 10 of 22 tests kept
- `test_tool_artisan_surfaces_db.py`: KEEP 2: reports and lists name every artisan of a tool; 2 of 6 tests kept
- `test_tool_craft_links.py`: KEEP 2: tool links are written, replaced and cleared exactly; unknown crafts are refused before writing; KEEP 1: contributors cannot link strangers' artisans or blank populated links; KEEP 2: replays repair only empty links and over-long joins are refused; KEEP 2: the migration is additive and backfills every tool; 16 of 51 tests kept
- `test_tool_height_columns.py`: KEEP 2: height and height in inches are separate cells; 1 of 5 tests kept
- `test_tool_multi_scope_db.py`: KEEP 2: shared tools show once per scope and never through a workshop the user cannot see; 4 of 8 tests kept
- `test_tool_scope_vectors.py`: KEEP 3: tool scope matches the shared vectors; KEEP 1: a visibility rule is carried into both artisan paths; 4 of 11 tests kept

## Artisans, cards, duplicates, merges and crafts

13 files and 156 tests before; 10 files and 71 tests after.

### Deleted files

- `test_artisan_card.py`: duplicate of the DR card tests; DR pins this module byte-identical across portals (10 tests)
- `test_artisan_card_qr_svg.py`: segno library output (2 tests)
- `test_artisan_experience_derivation.py`: display derivation of years of experience, no data written (8 tests)

### Deleted tests

`test_artisan_card_db.py`

- `test_bulk_issue_and_the_backfill_are_idempotent`: one-off backfill idempotency

`test_artisan_card_routes.py`

- `test_cluster_falls_back_to_district_then_place`: cluster label fallback, display only
- `test_unknown_artisan_is_404`: plain 404 for an unknown id
- `test_resolve_of_a_deleted_artisan_is_404`: same 404 rule as test 8
- `test_a6_pdf_and_no_aadhaar_line_without_last4`: same masking rule as test 12
- `test_photo_is_printed_when_present`: PDF layout
- `test_sheet_for_a_workshop_is_a4_with_ceil_n_over_ten_pages`: PDF layout
- `test_sheet_a6_is_one_card_per_page`: PDF layout
- `test_sheet_refuses_the_whole_request_when_any_artisan_is_unknown`: sheet request shape, covered by the cap and resolve tests
- `test_sheet_needs_exactly_one_source`: sheet request shape, covered by the cap and resolve tests
- `test_register_rows_carry_card_last4_and_linked_codes`: register field presence
- `test_backfill_is_idempotent`: one-off backfill idempotency

`test_artisan_duplicates_api.py`

- `test_create_accepts_at_most_twenty_acknowledged_ids`: list size bound on a field the hold tests already exercise
- `test_check_excludes_the_record_being_edited`: scoring detail
- `test_create_with_an_empty_list_is_held`: same hold path as test 10
- `test_a_below_hold_candidate_never_holds`: scoring threshold, covered by the shared vectors
- `test_the_kill_switch_turns_the_hold_off`: kill-switch plumbing
- `test_an_edit_rescores`: rescoring detail
- `test_a_dismissed_pair_stays_dismissed_through_a_rescan`: rescoring detail
- `test_the_queue_lists_counts_and_sorts`: queue sort order

`test_artisan_duplicates_scoring.py`

- `test_skeletons`: component vectors covered by the pair vectors
- `test_name_similarity`: component vectors covered by the pair vectors
- `test_designer_portal_vectors_are_skipped_here_not_lost`: vector filtering detail

`test_artisan_form_contract.py`

- `test_the_module_speaks_the_contracts_key_value_and_dates`: contract constants, no branching
- `test_the_module_speaks_the_contracts_required_answers`: contract constants, no branching
- `test_an_edit_counts_the_stored_date_but_never_an_explicit_null`: helper covered by test 13
- `test_an_old_shape_create_without_the_dates_lands_as_before`: same old-shape rule as test 4
- `test_an_old_shape_edit_of_a_legacy_record_lands_as_before`: same old-shape rule as test 4
- `test_an_edit_of_a_record_saved_before_the_rule_asks_for_both_dates`: same stored-value rule as test 13
- `test_an_edit_counts_the_stored_pehchan_answer`: same stored-value rule as test 13
- `test_each_client_draws_the_declared_labels_in_the_declared_order`: client labels and copy
- `test_each_client_carries_the_declared_copy_and_none_of_the_retired_words`: client labels and copy
- `test_both_clients_send_the_key_on_every_save`: source-text check of the clients

`test_artisan_merge.py`

- `test_the_preview_lays_both_records_side_by_side_and_counts_the_moves`: preview layout
- `test_resolve_picks_refuses_an_unknown_field_and_a_both_on_a_short_field`: field-pick validation detail
- `test_no_redirect_once_undone`: redirect cleanup after undo
- `test_candidates_pair_the_same_phone_or_the_same_name_in_the_same_place`: candidate pairing, covered by the scoring vectors
- `test_the_candidates_route_answers`: candidate pairing, covered by the scoring vectors
- `test_a_queued_workshop_patch_naming_the_merged_artisan_keeps_the_roster`: more queued-write variants of test 12
- `test_a_queued_workshop_create_naming_the_merged_artisan_links_the_survivor`: more queued-write variants of test 12
- `test_a_queued_tool_assignment_naming_the_merged_artisan_lands_on_the_survivor`: more queued-write variants of test 12
- `test_a_queued_comment_on_the_merged_artisan_lands_on_the_survivor`: more queued-write variants of test 12
- `test_the_researcher_who_recorded_the_merged_artisan_may_still_edit_it`: allowed path of the rule test 22 guards
- `test_merging_away_a_survivor_warns_and_the_old_undo_says_why_it_cannot`: warnings only
- `test_two_different_fingerprints_warn`: warnings only
- `test_undo_gives_the_fingerprint_back`: same undo restore as test 8
- `test_the_kept_records_own_newer_decision_stands_and_a_shared_link_folds`: same consent rule as test 29

`test_craft_catalogue_api.py`

- `test_merge_repoints_artisans_tools_workshops_and_media`: same merge rule as test 6
- `test_an_artisan_with_an_unknown_typed_craft_is_kept_for_review`: review queue variants
- `test_a_tool_with_no_craft_ticked_keeps_its_typed_name_for_review`: review queue variants
- `test_a_record_whose_text_now_matches_stays_in_the_queue_until_linked`: review queue variants
- `test_the_review_queue_lists_legacy_crafts_for_content_admins`: review queue variants
- `test_adopt_puts_a_legacy_craft_on_the_list`: review queue variants
- `test_categories_and_sub_categories`: category listing

`test_craft_master.py`

- `test_every_slug_is_unique_and_slug_shaped`: shape checks on a static file
- `test_every_state_is_a_state_union_territory_or_all_india`: shape checks on a static file
- `test_the_category_order_follows_the_file`: shape checks on a static file
- `test_seeded_ids_are_derived_from_slugs`: shape checks on a static file
- `test_names_that_differ_only_in_case_accents_ampersands_and_punctuation_normalise_alike`: matcher internals
- `test_the_fuzzy_score`: matcher internals
- `test_aliases_are_kept_once`: matcher internals
- `test_the_exact_and_alias_matchers_work_on_rows`: matcher internals
- `test_the_master_list_is_the_one_the_requirements_name`: same list check as test 1
- `test_every_shared_file_but_this_one_is_pinned`: meta check on the pin list

`test_craft_master_migration.py`

- `test_the_migration_seeds_every_row_of_the_file`: same as test 4

### Kept

- `test_artisan_card_db.py`: KEEP 2: one live card per artisan under racing reads and in the index; 2 of 3 tests kept
- `test_artisan_card_routes.py`: KEEP 2: concurrent reads issue one card; KEEP 1: the payload shows the face only; KEEP 1: every route is off while the flag is off; KEEP 2: reissue revokes the old code; KEEP 1: reissue needs edit rights; KEEP 1: bad check digits, forged tags and miss limits; KEEP 1: a designer card resolves only through its link; KEEP 1: the printed card masks the Aadhaar; KEEP 1: the sheet is capped at two hundred cards; KEEP 2: a card failure never fails the register or a create; KEEP 2: the migration holds one live card per artisan; 12 of 23 tests kept
- `test_artisan_duplicates_api.py`: KEEP 1: the check is rate limited per user; KEEP 3: the check body refuses unknown keys and takes the Aadhaar in the body only; KEEP 1: no identifier returned; the Aadhaar named only when typed; KEEP 1: the check reads through the record read rule; KEEP 3: a create without the field is never held; KEEP 5: an acknowledged candidate saves; KEEP 2: an idempotent replay returns the stored answer; 8 of 16 tests kept
- `test_artisan_duplicates_scoring.py`: KEEP 3: scoring against the shared vector file; KEEP 1: labels and payloads never reveal the Aadhaar; KEEP 5: the scan finds pairs only inside blocks; 6 of 9 tests kept
- `test_artisan_form_contract.py`: KEEP 3: the refusal sentence matches every shared vector; KEEP 3: the old client shape is never refused; KEEP 3: both schemas bound the key; a review edit cannot carry it; KEEP 3: a create under the contract is refused without the dates or the answer, and lands with them; KEEP 2: an edit keeps a stored date and refuses clearing it; KEEP 3: the sibling portal carries the same contract; 9 of 19 tests kept
- `test_artisan_merge.py`: KEEP 1: only admins reach the tool; KEEP 2: self-merges, interview collisions and unfinished merges are refused; KEEP 2: merge moves every child; undo restores within the window and keeps later edits; KEEP 1: snapshots past the window drop the raw number; KEEP 2: queued offline writes naming the merged artisan land on the survivor; KEEP 1: no allowance through the old id; KEEP 1: the preview masks and the merge never records the Aadhaar; KEEP 1: consent and withdrawals follow the merge and undo; KEEP 2: a printed card follows the merge and goes back on undo; 17 of 31 tests kept
- `test_artisan_merge_candidates_paging.py`: KEEP 5: every candidate pair is reachable and the first page keeps its keys; 2 of 2 tests kept
- `test_craft_catalogue_api.py`: KEEP 2: the matcher never creates a craft; KEEP 3: the catalogue response and its etag; KEEP 1: only a content admin sees inactive crafts and deletes, never one in use; KEEP 2: a new craft is written and bumps the version; KEEP 2: merge moves every reference; 6 of 13 tests kept
- `test_craft_master.py`: KEEP 2: the seeded list and every curated decision name real crafts; KEEP 3: off-list states are refused with the agreed error body; KEEP 3: the shared craft file is pinned and identical in both portals; 6 of 16 tests kept
- `test_craft_master_migration.py`: KEEP 2: the migration is generated, keeps every existing craft and lands the list; 3 of 4 tests kept

## Cross-portal identity, search, cards, codes, feeds and field voices

12 files and 217 tests before; 12 files and 98 tests after.

### Deleted tests

`test_cross_portal_cards.py`

- `test_peer_card_resolve_answers_a_consenting_artisan_with_the_card_code`: allowed paths
- `test_link_stores_the_designer_card_code_and_answers_with_this_portals`: allowed paths
- `test_put_replaces_the_designer_code_after_a_reissue_and_404s_without_a_link`: allowed paths
- `test_refresh_answers_with_this_portals_card_code`: allowed paths

`test_cross_portal_codes.py`

- `test_craft_codes_are_unique_and_slug_shaped`: code file shape checks
- `test_no_spelling_is_claimed_by_two_crafts`: code file shape checks
- `test_question_codes_are_unique_and_one_per_section_and_wording`: code file shape checks
- `test_every_question_this_portal_seeds_from_has_a_code`: code file shape checks
- `test_folding_examples`: code file shape checks
- `test_a_new_craft_with_a_shared_spelling_gets_its_code_and_the_code_row`: mapping and stamping variants
- `test_an_admin_spelling_resolves_and_an_unknown_one_does_not`: mapping and stamping variants
- `test_mapping_remembers_the_spelling_and_maps_its_twins`: mapping and stamping variants
- `test_every_fourth_workshop_question_has_a_code_after_reconcile`: mapping and stamping variants
- `test_a_new_crafts_code_is_set_after_its_provenance_stamp`: mapping and stamping variants
- `test_every_craft_minted_by_name_gets_a_code`: mapping and stamping variants
- `test_question_writes_reconcile_or_stamp_the_code`: mapping and stamping variants
- `test_every_public_site_craft_slug_is_a_shared_code`: mapping and stamping variants
- `test_every_craft_a_remembered_spelling_maps_gets_its_own_audit_entry`: mapping and stamping variants
- `test_mapping_reports_each_changed_craft_as_it_was_before`: mapping and stamping variants

`test_cross_portal_coverage.py`

- `test_the_feed_does_not_need_the_identity_flag`: flag and filter variants
- `test_every_request_is_logged_with_the_asking_account`: flag and filter variants
- `test_filters_apply_and_scheme_is_ignored`: flag and filter variants
- `test_this_portals_status_is_unchanged_by_the_coverage_flag`: flag and filter variants

`test_cross_portal_craft_feed.py`

- `test_this_portal_names_itself`: gate and shape variants
- `test_the_gate_needs_the_switch_and_a_long_token_and_nothing_else`: gate and shape variants
- `test_the_identity_or_search_switch_does_not_open_the_feed`: gate and shape variants
- `test_the_route_is_published_as_a_get`: gate and shape variants
- `test_every_status_is_sent_and_a_merge_only_names_a_target_in_the_feed`: gate and shape variants
- `test_a_reference_outside_the_feed_is_sent_as_null`: gate and shape variants
- `test_aliases_are_the_stored_strings_not_normalised`: gate and shape variants
- `test_every_time_carries_a_zone`: gate and shape variants
- `test_an_unknown_portal_is_refused`: gate and shape variants
- `test_off_answers_404_through_the_app`: variants over the whole app
- `test_a_missing_or_wrong_bearer_or_nonce_is_401_through_the_app`: variants over the whole app
- `test_the_answer_is_signed_the_way_kalavigyan_checks_it`: variants over the whole app
- `test_the_feed_needs_neither_the_identity_switch_nor_the_aadhaar_key`: variants over the whole app
- `test_the_whole_feed_is_one_kalavigyan_accepts`: variants over the whole app
- `test_every_status_is_in_the_feed_and_a_merge_target_is_too`: variants over the whole app
- `test_a_craft_is_sent_with_its_own_columns_and_raw_aliases`: variants over the whole app
- `test_categories_codes_and_spellings_are_all_sent`: variants over the whole app

`test_cross_portal_field_voices.py`

- `test_paging_is_stable_in_both_views_and_the_digest_matches`: paging stability detail

`test_cross_portal_identity.py`

- `test_the_code_is_the_stored_fingerprint_under_the_register_key`: fingerprint and status variants
- `test_a_rows_code_comes_from_its_fingerprint_then_its_legacy_number`: fingerprint and status variants
- `test_every_answer_key_is_named_in_the_consent`: fingerprint and status variants
- `test_the_clients_fall_back_to_the_servers_words`: fingerprint and status variants
- `test_lookup_by_aadhaar_code_matches_an_artisan_that_holds_only_the_fingerprint`: fingerprint and status variants
- `test_status_says_off_by_default_and_names_what_is_shared`: fingerprint and status variants
- `test_the_config_defaults_to_off`: fingerprint and status variants

`test_cross_portal_match.py`

- `test_refresh_follows_a_merge_and_its_undo`: merge-following variants
- `test_link_and_unlink_resolve_a_merged_id`: merge-following variants

`test_cross_portal_search_caller.py`

- `test_remote_items_merge_after_local_on_a_tie`: merge order and parameter details
- `test_the_peer_is_reported_available_whatever_the_scope`: merge order and parameter details
- `test_workshop_ids_are_local_so_the_peer_is_filtered_out`: merge order and parameter details
- `test_a_craft_is_sent_as_its_shared_code`: merge order and parameter details
- `test_search_needs_its_own_switch_not_the_identity_one`: merge order and parameter details
- `test_the_field_repository_names_the_designer_portal_when_it_cannot_reach_it`: merge order and parameter details
- `test_remote_record_maps_404_and_503`: merge order and parameter details
- `test_parse_types_keeps_vocabulary_order`: merge order and parameter details
- `test_the_default_sort_is_relevance_and_is_not_sent_to_the_peer`: merge order and parameter details
- `test_a_chosen_sort_reaches_the_local_query_and_the_peer`: merge order and parameter details

`test_cross_portal_search_peer.py`

- `test_a_typeless_page_moves_every_group_on_and_keeps_its_total`: paging and sort details
- `test_designer_only_types_answer_empty`: paging and sort details
- `test_a_record_is_a_read_only_card_or_404`: paging and sort details
- `test_a_sorted_peer_page_continues_the_same_name_order`: paging and sort details
- `test_an_unknown_sort_is_a_signed_422`: paging and sort details

`test_failed_job_supersede_db.py`

- `test_an_insights_retry_reuses_the_failed_row`: per-job-type variants
- `test_an_isolation_retry_reuses_the_failed_row`: per-job-type variants
- `test_a_questionnaire_retry_reuses_the_failed_row`: per-job-type variants
- `test_a_completion_clears_a_failure_left_by_an_older_path`: per-job-type variants
- `test_failed_lists_and_counts_leave_out_superseded_failures`: per-job-type variants

`test_field_voices_parity.py`

- `test_the_consent_purpose_enum_has_publication`: adapter and enum meta checks
- `test_the_portal_adapter_offers_the_whole_interface`: adapter and enum meta checks
- `test_the_package_reaches_the_portal_only_through_its_adapter`: adapter and enum meta checks

`test_field_voices_units.py`

- `test_the_vectors_name_only_the_legal_floor_kinds`: scrub and digest helpers
- `test_a_label_counts_what_it_scrubbed_and_names_what_it_nulled`: scrub and digest helpers
- `test_the_scrub_patterns_are_kalavigyans_in_its_order`: scrub and digest helpers
- `test_scrubbing_drops_nul_characters`: scrub and digest helpers
- `test_replacement_counts_are_a_list_because_their_kinds_are_never_sent_keys`: scrub and digest helpers
- `test_revision_is_the_sha256_of_the_sorted_compact_item_without_the_volatile_fields`: scrub and digest helpers
- `test_digest_is_one_sorted_line_per_live_item`: scrub and digest helpers
- `test_a_cursor_is_signed_base64url_json_and_round_trips`: scrub and digest helpers
- `test_views`: scrub and digest helpers
- `test_a_live_change_is_the_payload_with_its_stamp_and_a_gone_change_is_a_tombstone`: scrub and digest helpers
- `test_a_transcript_page_holds_at_most_twenty_changes`: page and rate details
- `test_a_transcript_page_stops_before_its_byte_budget_but_holds_one_change`: page and rate details
- `test_an_image_page_holds_a_hundred_and_signs_each_url`: page and rate details
- `test_a_page_echoes_its_stream_view_and_cursor_and_names_the_next`: page and rate details
- `test_the_rate_window_admits_six_hundred_calls_in_ten_minutes`: page and rate details
- `test_the_presigned_url_expires_half_a_window_after_its_reuse_ends`: page and rate details
- `test_the_copy_key_is_the_one_naming_exception`: copy helpers
- `test_a_copy_key_names_nothing_but_its_own_sha256`: copy helpers
- `test_a_transparent_source_stays_png_without_text_chunks`: copy helpers
- `test_an_opaque_png_becomes_a_jpeg`: copy helpers
- `test_the_copier_stores_once_per_original_and_stops_at_its_budget`: copy helpers
- `test_copy_of_names_the_original_and_its_content`: copy helpers
- `test_images_with_the_same_verified_content_are_one_item_under_the_earliest`: copy helpers
- `test_language_tags`: transcript, placement and credit details
- `test_a_long_turn_is_cut_at_sentence_ends`: transcript, placement and credit details
- `test_turns_become_segments_with_their_sources_times_and_scrubbing`: transcript, placement and credit details
- `test_a_markdown_transcript_has_lettered_speakers_and_untimed_segments`: transcript, placement and credit details
- `test_a_typed_transcript_is_plain_paragraphs_without_speakers`: transcript, placement and credit details
- `test_village_and_place_names_stay_in_the_text_and_the_titles_while_numbers_go`: transcript, placement and credit details
- `test_whole_session_takes_dictation_and_consent_clips_are_listed`: transcript, placement and credit details
- `test_crafts_follow_merges_and_take_the_first_tier_that_has_any`: transcript, placement and credit details
- `test_image_placements_and_the_never_rules`: transcript, placement and credit details
- `test_an_image_filed_on_a_person_a_session_or_a_workshop_is_placed_there`: transcript, placement and credit details
- `test_an_image_on_an_artisan_or_a_participant_field_is_marked_artisan_linked_whatever_else_it_links_to`: transcript, placement and credit details
- `test_a_portrait_comes_across_credited_to_the_person_it_is_filed_on`: transcript, placement and credit details
- `test_a_designers_profile_photo_comes_across_credited_to_the_designer`: transcript, placement and credit details
- `test_image_people_come_from_the_records_and_stage_rows`: transcript, placement and credit details
- `test_a_person_is_credited_by_the_name_the_portal_records`: transcript, placement and credit details
- `test_designers_are_only_a_designer_portal_kind`: transcript, placement and credit details
- `test_an_unknown_district_is_sent_as_null`: transcript, placement and credit details
- `test_moments_keep_their_offset_and_days_are_india_days`: transcript, placement and credit details
- `test_the_ledger_writes_only_what_changed`: transcript, placement and credit details
- `test_a_changed_subject_set_alone_rewrites_the_subjects_and_not_the_stamp`: transcript, placement and credit details
- `test_terraform_grants_the_api_key_put_get_and_delete_on_the_copy_prefix_only`: source-text check of Terraform
- `test_stamps_carry_microseconds`: stamp and naming details
- `test_this_portal_names_itself`: stamp and naming details

### Parametrize lists cut down

- `test_cross_portal_search_caller.py::test_an_unknown_sort_is_422_and_nothing_is_asked`: 7 to 3 cases

### Kept

- `test_cross_portal_cards.py`: KEEP 1: peer card resolve answers only consenting artisans, logs no code, is off with the flag; KEEP 2: malformed codes are refused and a moved code frees its first link; KEEP 3: the shared card module matches the sibling; 6 of 10 tests kept
- `test_cross_portal_codes.py`: KEEP 2: SQL folding matches Python and the migration seeds exactly the file, additively; KEEP 2: mapping never writes a shared spelling and reconcile is exact; KEEP 3: the sibling carries the same codes and implementation; KEEP 2: admin mappings are audited; 7 of 22 tests kept
- `test_cross_portal_coverage.py`: KEEP 1: the coverage feed is off by default, needs its token, is signed and sends aggregates only; 4 of 8 tests kept
- `test_cross_portal_craft_feed.py`: KEEP 1: the craft feed is off by default, needs its bearer and nonce, signs per the shared vector and keeps its contract; KEEP 1: each call is logged; 5 of 22 tests kept
- `test_cross_portal_field_voices.py`: KEEP 1: field voices publishes only scrubbed, consented material and withdraws it at the next read; 13 of 14 tests kept
- `test_cross_portal_identity.py`: KEEP 1: identity lookup needs consent, signs requests, never shares numbers, logs without numbers; KEEP 2: consent changes are audited; 12 of 19 tests kept
- `test_cross_portal_match.py`: KEEP 1: matching answers only consenting artisans with ids, is logged, bounded and rate limited; KEEP 2: merges keep the most recent consent decision; 6 of 8 tests kept
- `test_cross_portal_search_caller.py`: KEEP 1: unconsented artisans are dropped and the peer is called only when allowed and trusted only when signed; KEEP 3: the shared vocabulary matches the contract; KEEP 3: an unknown sort is a 422; 7 of 17 tests kept
- `test_cross_portal_search_peer.py`: KEEP 1: peer search is gated, signed, shareable-only, honours withdrawals, logs no query and is rate limited; 9 of 14 tests kept
- `test_failed_job_supersede_db.py`: KEEP 2: retries reuse the failed row and keep the parts already paid for; KEEP 2: the cleanup script removes only superseded failures; 3 of 8 tests kept
- `test_field_voices_parity.py`: KEEP 3: every shared field voices file and model matches in both portals; 4 of 7 tests kept
- `test_field_voices_units.py`: KEEP 1: transcripts and labels are scrubbed per the shared vectors and never-sent keys are refused everywhere; KEEP 1: forged or foreign cursors are refused; KEEP 1: neutral copies carry no metadata and oversized sources are not listed; KEEP 1: identity answers and documents are scrubbed or withheld; KEEP 1: the directory reads nothing finer than a district and no date of birth; KEEP 1: tombstones are never turned live and deleted records' images go; KEEP 1: the gates are off by default and answers are signed; 22 of 68 tests kept

## Search, datasets, mail, notifications, feedback and maps

26 files and 329 tests before; 24 files and 96 tests after.

### Deleted files

- `test_district_lineage.py`: district outline borrowing for the map (14 tests)
- `test_map_children.py`: map dropdown composition (8 tests)

### Deleted tests

`test_address_districts.py`

- `test_every_state_and_union_territory_has_districts`: district list shape and resolution variants
- `test_every_district_maps_to_exactly_one_state`: district list shape and resolution variants
- `test_districts_are_sorted_and_title_case_fixed_points`: district list shape and resolution variants
- `test_amendments_agree_with_the_list`: district list shape and resolution variants
- `test_every_alias_points_at_a_real_district_of_its_state`: district list shape and resolution variants
- `test_geocoder_spellings_reconcile`: district list shape and resolution variants
- `test_geocoder_silence_is_not_an_error`: district list shape and resolution variants
- `test_a_name_shared_by_two_states_resolves_per_state`: district list shape and resolution variants
- `test_wrong_state_error_lists_every_state_that_has_the_district`: district list shape and resolution variants
- `test_a_state_alias_still_scopes_the_district`: district list shape and resolution variants
- `test_unknown_district_names_the_list_vintage`: district list shape and resolution variants
- `test_blank_district_is_accepted_here`: district list shape and resolution variants
- `test_reference_payload_carries_the_districts_and_their_provenance`: district list shape and resolution variants
- `test_reference_payload_stays_small_enough_for_a_field_connection`: district list shape and resolution variants
- `test_balotra_is_present`: district list shape and resolution variants

`test_boundary_assets.py`

- `test_the_web_payload_decodes_to_the_polyline_count_the_manifest_claims`: map asset shape checks
- `test_the_android_binary_decodes_to_the_same_polylines`: map asset shape checks
- `test_every_point_is_inside_the_national_bounds`: map asset shape checks
- `test_every_asset_declares_the_outlines_bounds`: map asset shape checks
- `test_the_state_layer_is_much_smaller_than_the_district_layer`: map asset shape checks
- `test_kashmir_has_border_coverage`: map asset shape checks
- `test_the_manifest_records_its_sources_and_its_gap`: map asset shape checks

`test_coverage_shapes.py`

- `test_the_shapes_decode_and_key_by_register_codes`: shape file checks
- `test_depiction_outline_tolerance_and_centroids_all_pass`: shape file checks
- `test_the_depiction_points_named_in_the_design`: shape file checks

`test_dataset_api.py`

- `test_an_ordinary_session_token_still_works_everywhere`: allowed path
- `test_the_token_route_is_not_swallowed_as_a_dataset_name`: route matching details
- `test_the_suffixed_routes_are_not_read_as_dataset_names`: route matching details
- `test_an_unknown_dataset_is_a_404_that_lists_the_real_ones`: route matching details
- `test_no_filters_means_no_predicate`: filter clause details
- `test_every_filter_composes_under_and`: filter clause details
- `test_the_workshops_table_filters_on_its_own_primary_key`: filter clause details
- `test_artisans_use_the_shared_three_way_reachability_clause`: filter clause details
- `test_crafts_reach_a_workshop_by_column_or_by_the_join_table`: filter clause details
- `test_an_unassigned_craft_must_be_unlinked_by_BOTH_readings`: filter clause details
- `test_unassigned_only_against_the_workshops_table_matches_nothing`: filter clause details
- `test_unassigned_widens_the_other_tables_to_null_workshops`: filter clause details
- `test_tools_reach_a_workshop_through_their_linked_artisans_too`: filter clause details
- `test_the_stream_stops_on_a_short_batch_without_an_extra_query`: stream and column details
- `test_the_stream_preserves_the_callers_filter_alongside_the_cursor`: stream and column details
- `test_csv_columns_come_from_the_shared_field_registry`: stream and column details
- `test_every_dataset_loads_the_relations_its_csv_columns_read`: stream and column details
- `test_the_relation_map_covers_every_dataset_with_a_csv_form`: stream and column details
- `test_the_craft_workshops_column_actually_renders_a_title`: stream and column details
- `test_the_advertised_columns_match_the_registry_for_every_dataset`: stream and column details
- `test_process_media_is_resolved_by_tag_not_by_an_absent_relation`: stream and column details
- `test_a_dataset_the_registry_does_not_describe_has_no_csv_form`: stream and column details

`test_email_outbox.py`

- `test_a_message_is_sent_and_logged_on_its_row`: notice routing and display details
- `test_which_status_moves_earn_an_e_mail`: notice routing and display details
- `test_handing_in_e_mails_the_creator_and_a_decision_e_mails_the_assignee`: notice routing and display details
- `test_a_task_notice_failure_never_reaches_the_request`: notice routing and display details
- `test_the_access_e_mail_reaches_an_address_with_no_account_yet`: notice routing and display details
- `test_a_task_notice_lands_in_app_even_with_mail_off`: notice routing and display details
- `test_nobody_hears_in_app_about_their_own_move`: notice routing and display details
- `test_a_password_notice_lands_in_app_once`: notice routing and display details
- `test_the_access_e_mail_to_an_existing_account_is_in_app_too`: notice routing and display details
- `test_notify_keeps_only_app_paths_and_clips_long_text`: notice routing and display details
- `test_the_serialized_notice_says_read_in_words`: notice routing and display details
- `test_a_real_address_is_still_sent`: notice routing and display details

`test_email_triggers.py`

- `test_admitting_with_an_invitation_e_mails_the_address`: trigger routing details
- `test_approving_a_request_with_an_invitation_e_mails_it`: trigger routing details
- `test_handing_a_task_in_is_passed_on_as_a_move_by_the_assignee`: trigger routing details
- `test_sending_a_task_back_is_passed_on_as_a_managers_move`: trigger routing details

`test_geography.py`

- `test_every_state_the_validator_accepts_has_a_seat`: seat table and map placement details
- `test_the_seat_table_invents_no_states`: seat table and map placement details
- `test_every_seat_is_inside_india`: seat table and map placement details
- `test_seats_are_reachable_through_any_spelling_the_validator_accepts`: seat table and map placement details
- `test_haryana_punjab_and_chandigarh_share_one_seat_deliberately`: seat table and map placement details
- `test_every_atlas_anchor_names_a_district_the_validator_knows`: seat table and map placement details
- `test_the_atlas_seeds_the_districts_it_names`: seat table and map placement details
- `test_a_district_with_no_pin_falls_back_to_its_learned_anchor`: seat table and map placement details
- `test_an_unanchored_district_is_drawn_at_the_state_seat_and_says_so`: seat table and map placement details
- `test_a_state_with_no_district_still_places`: seat table and map placement details
- `test_the_atlas_path_keeps_its_own_precision`: seat table and map placement details
- `test_the_state_level_drops_the_district_from_the_key`: seat table and map placement details
- `test_the_state_level_falls_back_to_the_seat_without_a_coordinate`: seat table and map placement details
- `test_the_nation_level_folds_everything_into_one_key`: seat table and map placement details
- `test_the_nation_level_needs_something_to_stand_on`: seat table and map placement details
- `test_the_level_parameter_defaults_rather_than_failing`: seat table and map placement details
- `test_the_state_is_part_of_every_district_key`: seat table and map placement details
- `test_every_stated_key_round_trips`: seat table and map placement details
- `test_a_key_that_is_not_a_stated_key_parses_to_nothing`: seat table and map placement details
- `test_the_weighted_mean_follows_the_record_counts`: seat table and map placement details
- `test_address_completeness_counts_what_a_researcher_can_act_on`: seat table and map placement details

`test_lgd_register.py`

- `test_pending_entries_are_few_and_say_why`: register details
- `test_names_equal_the_canonical_names`: register details
- `test_list_version_matches_the_district_list`: register details
- `test_well_known_codes`: register details

`test_lgd_resolve.py`

- `test_register_aliases_resolve`: resolution variants
- `test_canonical_text_is_canonical`: resolution variants
- `test_a_geo_alias_row_wins_over_state_only_and_unmatched`: resolution variants
- `test_place_atlas_is_the_last_resort`: resolution variants
- `test_lineage_districts_report_their_parent_and_delhi_its_state`: resolution variants
- `test_a_pending_district_resolves_to_its_state_and_says_so`: resolution variants

`test_mailer.py`

- `test_mail_is_on_exactly_when_a_from_address_is_set`: configuration and wording details
- `test_the_request_carries_both_parts_the_sender_and_the_reply_to`: configuration and wording details
- `test_the_access_e_mail_points_at_sign_in`: configuration and wording details
- `test_real_addresses_are_not_reserved`: configuration and wording details

`test_map_coverage.py`

- `test_counts_per_unit_for_each_bucket`: map counting and filter details
- `test_units_are_sparse`: map counting and filter details
- `test_state_level_folds_districts_into_their_state`: map counting and filter details
- `test_craft_filter`: map counting and filter details
- `test_scheme_filter_reaches_records_through_their_workshop`: map counting and filter details
- `test_fy_boundary_is_1_april_ist`: map counting and filter details
- `test_catalogue_lists_the_shared_crafts_the_schemes_and_the_years`: map counting and filter details
- `test_gaps`: map counting and filter details
- `test_gaps_narrow_to_one_state`: map counting and filter details
- `test_markers_use_the_pin_then_the_district_centroid`: map counting and filter details
- `test_truncation_flags`: map counting and filter details
- `test_unmatched_count_and_the_admin_sample`: map counting and filter details
- `test_unit_records_page_with_links_and_names_only`: map counting and filter details
- `test_unit_records_cursor`: map counting and filter details
- `test_the_fold_is_cached_per_scope`: map counting and filter details
- `test_the_unmatched_report`: map counting and filter details

`test_map_crafts.py`

- `test_the_dry_run_equals_the_curated_table`: curated table and report details
- `test_free_text_follows_the_same_decisions`: curated table and report details
- `test_the_report_has_the_agreed_columns`: curated table and report details

`test_map_narrowing.py`

- `test_a_state_key_at_state_level_covers_every_district`: map narrowing variants
- `test_a_state_key_at_district_level_covers_only_the_districtless`: map narrowing variants
- `test_a_district_that_does_not_resolve_lands_on_the_state_pin`: map narrowing variants
- `test_a_legacy_spelling_in_the_column_still_matches_its_canonical_key`: map narrowing variants
- `test_the_pair_is_matched_as_a_pair`: map narrowing variants
- `test_the_nation_pin_claims_every_resolvable_state`: map narrowing variants
- `test_the_nation_pins_atlas_branch_is_not_dead`: map narrowing variants
- `test_the_atlas_branch_still_narrows_by_state_and_district`: map narrowing variants
- `test_a_state_pin_at_district_level_admits_only_places_with_no_district`: map narrowing variants

`test_map_point_keys.py`

- `test_a_point_key_survives_being_a_url_path_segment`: key encoding details
- `test_every_stated_key_the_map_can_emit_parses_back`: key encoding details
- `test_the_cluster_size_is_part_of_the_capture_key`: key encoding details

`test_map_points_folding.py`

- `test_a_stated_address_beats_the_place_text`: folding precedence details
- `test_the_place_text_is_the_fallback_and_says_so`: folding precedence details
- `test_a_location_with_no_state_falls_through_to_the_place_text`: folding precedence details
- `test_a_subject_pin_beats_the_district_anchor`: folding precedence details
- `test_a_pin_with_no_administrative_name_is_still_placed`: folding precedence details
- `test_the_pin_rung_is_only_reached_after_the_named_ones`: folding precedence details
- `test_half_a_pin_does_not_reach_the_pin_rung`: folding precedence details
- `test_the_pin_rung_clusters_at_the_radius_it_is_given`: folding precedence details
- `test_a_nameless_pin_folds_into_the_nation_pin_at_nation_level`: folding precedence details
- `test_counts_and_totals_fold_per_bucket`: folding precedence details
- `test_the_position_is_the_weighted_mean_of_what_folded_in`: folding precedence details
- `test_grouping_to_a_district_keeps_the_finer_names`: folding precedence details
- `test_pinned_records_are_counted_separately_from_looked_up_ones`: folding precedence details
- `test_unplaced_is_ordered_busiest_first`: folding precedence details
- `test_a_zero_count_group_is_ignored_entirely`: folding precedence details
- `test_media_groups_carry_no_place_and_still_fold`: folding precedence details
- `test_the_state_level_folds_two_districts_into_one_point`: folding precedence details
- `test_the_nation_level_folds_two_states_into_one_point`: folding precedence details
- `test_an_unanchored_district_is_drawn_at_its_state_seat`: folding precedence details

`test_notifications_api.py`

- `test_pages_follow_the_last_id_shown`: paging and marking variants
- `test_notices_written_in_the_same_instant_page_by_id`: paging and marking variants
- `test_marking_one_read_is_idempotent_and_keeps_the_first_moment`: paging and marking variants
- `test_a_batch_marks_the_named_ones_and_all_marks_the_rest`: paging and marking variants
- `test_the_digest_switch_reads_on_by_default_with_the_latest_summary`: paging and marking variants
- `test_the_digest_switch_saves_and_answers_with_the_same_shape`: paging and marking variants

`test_place_atlas.py`

- `test_town_wins_over_the_state_beside_it`: place resolution variants
- `test_a_bare_state_stays_a_bare_state`: place resolution variants
- `test_a_state_is_consumed_but_a_town_beside_it_still_resolves`: place resolution variants
- `test_the_spellings_one_place_arrived_under_all_agree`: place resolution variants
- `test_a_pincode_digit_that_fell_into_the_state_name`: place resolution variants
- `test_akola_is_the_rajasthan_one`: place resolution variants
- `test_a_town_inside_a_long_postal_address`: place resolution variants

`test_search_embeddings.py`

- `test_no_vector_column_means_text_mode`: embedding mechanics
- `test_the_wrong_shape_is_refused`: embedding mechanics
- `test_embed_pending_skips_unchanged_documents`: embedding mechanics
- `test_hybrid_mode_ranks_by_meaning`: embedding mechanics
- `test_the_query_embedding_is_cached`: embedding mechanics
- `test_vector_literal_is_pgvector_text`: embedding mechanics

`test_search_index_builders.py`

- `test_every_type_builds_a_document`: document building details
- `test_open_paths_are_stable`: document building details
- `test_a_transcriptless_file_has_no_transcript_document`: document building details
- `test_the_body_is_capped`: document building details
- `test_a_file_takes_the_artisans_of_the_record_it_hangs_off`: document building details
- `test_open_path_quotes_the_id_and_covers_every_local_type`: document building details
- `test_content_hash_covers_title_subtitle_and_body_only`: document building details

`test_search_merge_links.py`

- `test_the_same_artisan_in_both_portals_is_one_result_with_also_in`: merge and ordering details
- `test_transcript_items_carry_their_moment_and_kind`: merge and ordering details
- `test_the_peer_may_send_the_moment_and_kind`: merge and ordering details
- `test_query_terms_drop_single_letters`: merge and ordering details
- `test_no_moment_lookup_without_items`: merge and ordering details
- `test_a_name_sort_interleaves_both_portals_with_ties_local_first`: merge and ordering details
- `test_a_recorded_sort_puts_undated_records_last_in_either_direction`: merge and ordering details
- `test_relevance_keeps_the_fused_rank_order`: merge and ordering details
- `test_build_sql_orders_the_whole_match_set_by_each_key`: merge and ordering details
- `test_a_sorted_query_keeps_vector_hits_in_the_ordered_set`: merge and ordering details
- `test_the_default_sort_builds_the_relevance_query_unchanged`: merge and ordering details

`test_search_triggers.py`

- `test_insert_and_update_enqueue_the_record`: enqueue variants
- `test_a_step_change_enqueues_its_process`: enqueue variants
- `test_an_answer_change_enqueues_its_interview`: enqueue variants
- `test_a_failed_build_goes_back_on_the_queue`: enqueue variants
- `test_reindex_all_queues_one_type`: enqueue variants
- `test_compaction_keeps_one_row_per_record`: enqueue variants
- `test_a_file_on_a_product_follows_the_products_artisan`: enqueue variants
- `test_a_tool_reaches_a_workshop_through_its_linked_artisan`: enqueue variants

`test_search_unified.py`

- `test_a_typo_finds_the_word_through_trigram`: ranking and paging variants
- `test_a_devanagari_token_matches_through_simple`: ranking and paging variants
- `test_an_english_stem_matches`: ranking and paging variants
- `test_snippets_are_plain_text_with_highlight_ranges`: ranking and paging variants
- `test_groups_come_in_vocabulary_order_with_totals`: ranking and paging variants
- `test_every_account_reads_every_record_here`: ranking and paging variants
- `test_limit_caps_each_group_and_type_pages`: ranking and paging variants
- `test_the_all_view_answers_every_group_with_readable_items`: ranking and paging variants
- `test_filters_narrow_the_result`: ranking and paging variants
- `test_local_types_are_the_vocabulary_without_the_designer_types`: ranking and paging variants
- `test_a_workshop_filter_finds_a_tool_through_its_linked_artisan`: ranking and paging variants
- `test_a_suggestion_carries_its_own_result_count`: ranking and paging variants
- `test_a_name_sort_orders_every_match_and_pages_without_gaps`: ranking and paging variants
- `test_a_recorded_sort_pages_the_same_order_as_the_index_dates`: ranking and paging variants
- `test_a_sorted_all_view_keeps_the_relevance_totals`: ranking and paging variants

`test_shared_map_files.py`

- `test_the_web_and_android_read_one_parity_fixture`: fixture and symbol checks
- `test_the_district_polygons_are_present_and_framed_like_the_outline`: fixture and symbol checks
- `test_the_shared_kotlin_names_no_portal_specific_symbol`: fixture and symbol checks

### Parametrize lists cut down

- `test_email_outbox.py::test_a_reserved_address_is_skipped_not_sent_and_not_logged`: 5 to 3 cases
- `test_mailer.py::test_reserved_addresses_are_recognised`: 14 to 3 cases

### Kept

- `test_address_districts.py`: KEEP 3: unreconcilable, dissolved, wrong-state and stateless districts are refused rather than stored as free text; 5 of 20 tests kept
- `test_boundary_assets.py`: KEEP 3: the web and Android map encodings describe the same geometry; 1 of 8 tests kept
- `test_coverage_shapes.py`: KEEP 3: the server centroids and versions match the shapes; 1 of 4 tests kept
- `test_dataset_api.py`: KEEP 1: dataset tokens open only the dataset API and only for admins; KEEP 1: minting dataset tokens is admin-only, leaks nothing and cannot be forged; KEEP 1: media belongs to its uploader and identity numbers are masked unless a master admin asks; KEEP 2: the stream walks every record and the CSV matches the catalogue; 18 of 40 tests kept
- `test_email_outbox.py`: KEEP 1: nothing is sent without mail, retries are safe and no log carries an address; KEEP 1: no mail about your own move, opt-outs and reserved addresses are honoured; KEEP 2: a mail failure still writes the in-app notice and never raises; 8 of 20 tests kept
- `test_email_triggers.py`: KEEP 1: admitting without asking mails nobody and opt-outs are kept; 2 of 6 tests kept
- `test_geography.py`: KEEP 2: no state means unplaced rather than a guess; KEEP 2: a subject pin is used and reported as measured; 2 of 23 tests kept
- `test_lgd_register.py`: KEEP 2: every district has one unique code; KEEP 3: the sibling portal carries the same register and service; 3 of 7 tests kept
- `test_lgd_resolve.py`: KEEP 2: a district of another state is never assigned that state, and unknown text is unmatched; 2 of 8 tests kept
- `test_mailer.py`: KEEP 1: refusals are classified, task notices are escaped and reserved addresses recognised; 3 of 7 tests kept
- `test_map_coverage.py`: KEEP 1: no identity or address field leaves and aliases are admin-only; KEEP 2: aliases move rows with an audit and never across states; 4 of 20 tests kept
- `test_map_crafts.py`: KEEP 2: applying the craft map leaves nothing to move and the seed never undoes an admin decision; 2 of 5 tests kept
- `test_map_narrowing.py`: KEEP 2: a non-state matches nothing and half a pin is not a pin; 2 of 11 tests kept
- `test_map_point_keys.py`: KEEP 2: a capture key is never mistaken for a stated one; 1 of 4 tests kept
- `test_map_point_records_paging.py`: KEEP 5: a map point pages to its last record; 1 of 1 tests kept
- `test_map_points_folding.py`: KEEP 2: unplaced records are reported, never dropped, and folding never changes totals; 3 of 22 tests kept
- `test_notifications_api.py`: KEEP 1: notices are the caller's own and others' are never found or marked; pages are bounded; KEEP 5: unread paging survives opening the last notice; 6 of 12 tests kept
- `test_place_atlas.py`: KEEP 2: unresolvable places say so and precision is never overstated; 2 of 9 tests kept
- `test_search_embeddings.py`: KEEP 5: search falls back to text when off or failing and one bad document never blocks the rest; 5 of 11 tests kept
- `test_search_index_builders.py`: KEEP 1: no identity value or unconsented record reaches the index, and withdrawal unshares; KEEP 2: missing and designer types build nothing; 7 of 14 tests kept
- `test_search_merge_links.py`: KEEP 1: only listed sort keys and directions ever reach SQL; 2 of 13 tests kept
- `test_search_triggers.py`: KEEP 1: deleted records and media leave the index at once; KEEP 1: a consent change reaches the artisan and its dependents; KEEP 2: a drain never loses what it read and failed builds are queued again; 5 of 13 tests kept
- `test_search_unified.py`: KEEP 1: search is off with its flag, applies the scope everywhere and rechecks consent; KEEP 5: the all view pages every group to its last record; KEEP 3: queries are bounded and unknown sorts are a 422; KEEP 5: an exact title hit ranks first; 8 of 23 tests kept
- `test_shared_map_files.py`: KEEP 3: the shared map files match the other portal; 3 of 6 tests kept

## Script self-tests

### Deleted tests

`scripts/ci/test_failing_first.py`

- `test_a_collection_error_with_the_fix_reverted_is_not_proof`: runner edge case; the three proof verdicts are kept
- `test_a_run_that_writes_no_report_is_not_proof`: runner edge case; the three proof verdicts are kept
- `test_tests_that_only_skip_at_head_fail_the_run`: runner edge case; the three proof verdicts are kept
- `test_a_file_the_fix_added_is_removed_for_the_proof_and_restored`: runner edge case; the three proof verdicts are kept
- `test_identical_revert_paths_are_refused`: runner edge case; the three proof verdicts are kept
- `test_an_unknown_commit_is_refused`: runner edge case; the three proof verdicts are kept
- `test_local_changes_to_a_revert_path_are_left_alone`: runner edge case; the three proof verdicts are kept
- `test_every_entry_is_checked_and_the_tree_is_restored_after_each`: runner edge case; the three proof verdicts are kept
- `test_an_empty_manifest_passes`: manifest parsing; failing_first.py refuses a bad manifest when it runs
- `test_a_well_formed_manifest_loads`: manifest parsing; failing_first.py refuses a bad manifest when it runs
- `test_malformed_manifests_are_refused`: manifest parsing; failing_first.py refuses a bad manifest when it runs
- `test_an_assertion_failure_with_the_fix_reverted_is_proof`: slow real-pytest variant of the kept verdicts
- `test_an_import_error_with_the_fix_reverted_is_not_proof`: slow real-pytest variant of the kept verdicts

`scripts/release_gate/test_gate.py`

- `test_sign_in_then_reads_carry_the_token`: token and result bookkeeping; the read-only and write-refusal tests are kept
- `test_results_record_counts_rows_and_the_verdict`: token and result bookkeeping; the read-only and write-refusal tests are kept
- `test_the_summary_fails_when_nothing_ran_or_a_check_failed`: token and result bookkeeping; the read-only and write-refusal tests are kept

`scripts/tools/test_strip_comments.py`

- `test_docstring_only_bodies_get_pass`: per-format variant; one case per language family is kept
- `test_docstring_followed_by_statement_on_the_same_line`: per-format variant; one case per language family is kept
- `test_files_reading_doc_keep_docstrings`: per-format variant; one case per language family is kept
- `test_crlf_preserved`: per-format variant; one case per language family is kept
- `test_comment_only_file_becomes_empty`: per-format variant; one case per language family is kept
- `test_regex_after_keyword_and_division_after_value`: per-format variant; one case per language family is kept
- `test_regex_with_slash_in_class`: per-format variant; one case per language family is kept
- `test_hashbang_and_js_type_annotations`: per-format variant; one case per language family is kept
- `test_glued_block_comment_keeps_tokens_apart`: per-format variant; one case per language family is kept
- `test_kotlin_crlf`: per-format variant; one case per language family is kept
- `test_java_text_block`: per-format variant; one case per language family is kept
- `test_gradle_kts`: per-format variant; one case per language family is kept
- `test_css`: per-format variant; one case per language family is kept
- `test_sql`: per-format variant; one case per language family is kept
- `test_xml`: per-format variant; one case per language family is kept
- `test_toml`: per-format variant; one case per language family is kept
- `test_properties`: per-format variant; one case per language family is kept
- `test_dotenv`: per-format variant; one case per language family is kept
- `test_a_quoted_heredoc_fed_to_a_shell_is_shell_code`: heredoc variant of the kept shell and workflow cases
- `test_a_workflow_heredoc_fed_to_a_remote_shell_is_stripped`: heredoc variant of the kept shell and workflow cases
- `test_the_workflow_parse_check_reads_shell_heredocs_only`: heredoc variant of the kept shell and workflow cases
- `test_dockerfile`: per-format variant; one case per language family is kept
- `test_plain_yaml_block_scalars_are_data`: per-format variant; one case per language family is kept
- `test_generated_and_minified_content`: scope variant; the exclusions case is kept
- `test_check_write_and_out`: CLI write plumbing; lex errors are kept

## Second pass, 2026-12-24

A second prune of `backend/tests/`, ordered by the CI timings and then by kind, under `docs/trace-programme/TEST_PRUNE_RULES.md`. Edits were deletions only: whole files, whole tests, parametrize cases and loop variants, plus the helpers and seed rows that lost their last reader. No kept assertion was loosened. Where a line in the first-pass sections above names a test or a count that this pass changed, the lists below are current.

The levers:

- Exhaustive role, tier and route fan-outs cut to their boundary cases. Lists read from `shared/` stay whole.
- One behaviour tested at two layers keeps the cheaper test that still holds the assertion.
- A copy of a designer-portal test is deleted only when it is byte-identical and every module it reaches is the same in both portals and pinned in `shared/`. A copy whose path reaches a module this portal holds differently stays.
- Banned kinds deleted: source-text reads, copy, mock-only, constants, framework behaviour and internal helpers.

Counted with `count_tests.py`: 280 files and 1551 `def test_` before, 268 and 1330 after. Cases are the collected cases from the integration run before this pass, less the cases removed here.

| | Files | Tests | Cases |
|---|---:|---:|---:|
| Before | 280 | 1551 | 2484 |
| After | 268 | 1330 | 1941 |

Speed changes in the same pass:

- `tests/conftest.py` lowers `security.BCRYPT_ROUNDS` to 4 for the whole session (`_cheap_password_hashes`). `hash_password` reads the constant when it is called, so every password a fixture or a test sets is hashed at cost 4 instead of 12; production keeps 12. Stored hashes made at cost 12, such as the ones `test_password_hash_compat.py` and `test_auth_library_swap.py` verify, still verify at 12, and no test asserts the cost of a new hash.
- The 100,000-row memory test moved from `test_report_xlsx.py` to `test_report_budget.py` as `test_a_production_sized_sheet_of_a_hundred_thousand_rows_stays_within_memory`, behind `REPORT_PRODUCTION=1`. It ran twice per full run before (about 53 s each, in Backend tests and in a DB shard) and now runs once, in the "Report workbook budget" job, whose budget step went from 39 s to 72 s (Checks run 51562491415 against 51523080222). Its assertions are unchanged.

Decided after review:

- `test_record_update_precondition.py` keeps its two route checks: every update route takes `expectedUpdatedAt` out of the body, and asks it before the audit row is written. They read the route source, but no other test holds that order on these five routes.
- `test_media_naming.py` stays. `naming.file_name` puts this portal's own `naming_portal.PORTAL` first in every name, and that module is not pinned, so the length fit in `test_a_long_name_keeps_its_tail_and_its_number` differs from the designer portal's.

- Five copies of designer-portal tests are deleted because the designer-portal copies run the same pinned code:
  - `test_data_explorer_memory.py` and `test_data_explorer_round5.py`. Everything they call is pinned in `shared/transcription.sha256`, and their portal-specific collaborators, `db` and `_browser`, are patched.
  - `test_data_transcripts_paging.py`. `transcript_list` and `_folder_transcripts` are pinned route code, and `_browser`, `walk.manifest_files`, `db` and `withheld_ids` are patched.
  - `test_data_transcripts_docx.py`. The only unpinned code on its path is `naming_portal`, through the download's file name, and none of its assertions depend on that prefix.
  - `test_data_explorer_reach.py`. After the designer-portal cuts, its one test hands `reach.workshop_totals` a fake browser. This portal's own path, the real `data_browser` (which has no `_live`), is proved by `test_data_explorer_reach_db.py::test_every_by_workshop_folder_counts_what_its_zip_walk_holds` through `GET /api/data/tree`.

Checks no test makes any more:

- The weekly-digest kill switch.
- The tree sort test orders name ascending, recorded descending and duration ascending. No test orders by size, type, added or modified, or by name descending.
- A14 in `docs/DATA_EXPLORER.md`: statement counts that stay flat as a folder grows, and the manifest memory bound. These were performance checks.
- Fake-client checks of the questionnaire backfill's `--catch-up` and `--sha-only` modes, and of `reconcile_interview_set_keys.py`'s fold. All three are one-shot scripts that have already run in production.

Nothing was kept whole only because a workflow names it, and no CI job or step is left empty. `failing_first.json`, `targeted.txt` and `targeted-0.0.4-fix.txt` name nothing that was deleted.

By area, with every deleted file and test and its reason:

| Area | Files before | Files after | Tests before | Tests after | Cases before | Cases after |
|---|---:|---:|---:|---:|---:|---:|
| Sign-in, passwords, two-step, providers and Aadhaar | 16 | 16 | 180 | 168 | 251 | 218 |
| Permissions, access gate, rosters and privacy | 9 | 9 | 54 | 54 | 205 | 94 |
| Designers, workshops and outcomes | 8 | 8 | 27 | 23 | 28 | 24 |
| Stages, custom sections, ratings, reviews and tasks | 11 | 11 | 53 | 44 | 107 | 47 |
| Annual plan, sanction orders, ministry exports, badges, digests, notifications and usage | 7 | 7 | 41 | 36 | 50 | 40 |
| Record writes, provenance, references and rich text | 11 | 10 | 69 | 61 | 145 | 120 |
| Platform: idempotency, rate limits, proxies, request contract, releases and tool links | 28 | 27 | 124 | 103 | 194 | 165 |
| AI features, dictation, transcript insights and media access | 25 | 25 | 124 | 118 | 163 | 129 |
| Data explorer, data report routes, datasets, search and exports | 29 | 24 | 137 | 83 | 156 | 99 |
| Artisans, crafts, maps, geography and cross-portal | 37 | 34 | 163 | 139 | 326 | 271 |
| Questionnaire | 34 | 32 | 174 | 143 | 183 | 152 |
| Shared trees: transcription, data explorer units, field voices, questionnaire, archive | 31 | 31 | 255 | 208 | 469 | 375 |
| Left to other lanes and the lane coordinator, or off limits this pass | 34 | 34 | 150 | 150 | 207 | 207 |
| **Total, backend/tests** | **280** | **268** | **1551** | **1330** | **2484** | **1941** |

### Sign-in, passwords, two-step, providers and Aadhaar

Deleted tests:

`test_aadhaar_fingerprint.py`

- `test_the_drop_migration_ships_guarded`: same decision as DR: source-text read of an applied migration file plus a constant

`test_auth_library_swap.py`

- `test_bcrypt_refuses_more_than_72_bytes_and_the_count_is_in_bytes`: same password_storage_problem rule (72 bytes counted in UTF-8, round trip at 72) as test_creating_a_user_refuses_a_password_bcrypt_cannot_store; hash_password's own call of it is shown by test_a_nul_in_a_password_is_never_a_match

`test_identity_masking.py`

- `test_the_registry_and_the_api_mask_the_card_number_identically`: formatter consistency; the full number never printed is test_no_surface_built_from_the_registry_prints_a_full_number, the Aadhaar mask on exports is test_aadhaar_fingerprint.py::test_every_export_surface_prints_the_mask_from_the_last_four
- `test_both_masked_numbers_are_dropped_and_real_ones_are_kept`: internal helper exercised through a public path: test_saving_the_form_with_both_numbers_masked_writes_neither and test_a_real_new_card_number_still_saves drive the same function through PATCH; a real Aadhaar saving is the fingerprint register/edit test

`test_oidc_sign_in.py`

- `test_a_token_signed_by_an_unpublished_key_is_refused`: same decision as DR: same branch as test_a_tampered_payload_is_refused; route-level forged token in test_oidc_sign_in_admission.py

`test_secret_verdicts.py`

- `test_a_verdict_written_under_a_different_pepper_is_ignored_not_trusted`: identical twin kept identical (managed_secrets differs between portals, so the DR decision is applied rather than deleting the FR copy)

`test_signin_role_contract.py`

- `test_the_vectors_at_sign_in_never_move_an_existing_account`: same decision as DR; the file stays byte-identical because test_the_sibling_portal_carries_the_same_rule compares it across the portals

`test_signin_role_once.py`

- `test_no_sign_in_door_writes_a_role_from_the_list`: same decision as DR: source-text read (inspect.getsource)

`test_two_factor.py`

- `test_turning_it_off_with_a_recovery_code`: one disable proof per portal: test_turning_it_off_needs_a_current_code disables and checks the secret and codes are wiped; a recovery code reaching disable is test_recovery_codes_have_their_own_smaller_budget
- `test_cancel_needs_a_session`: framework behaviour: the route's get_current_user dependency; no record or secret is reachable without a session

`test_user_identity_cache.py`

- `test_every_module_that_writes_a_user_row_also_invalidates_the_identity_cache`: source-text read: regex over every backend .py file plus a hard-coded writer list; behaviour stays guarded by test_a_demotion_lands_on_the_next_request_once_the_write_invalidates and the TTL backstop test
- `test_a_missing_user_is_never_cached_so_it_401s_every_single_time`: query-count and internal cache state; a deleted account refused is test_a_deleted_account_stops_authenticating_immediately

Cases cut:

- `test_aadhaar_fingerprint.py::test_an_aadhaar_in_a_logged_query_string_is_redacted`, 4 to 2: same decision as DR: kept no separator and %20
- `test_aadhaar_fingerprint.py::test_every_spelling_of_one_number_is_one_fingerprint`, 3 to 2: same decision as DR: surrounding spaces are the whitespace class already covered
- `test_aadhaar_fingerprint.py::test_no_key_means_nothing_is_stored`, 1 to 1: same decision as DR: loop cut to None and too short
- `test_aadhaar_fingerprint.py::test_only_the_normalised_number_is_fingerprinted`, 5 to 3: same decision as DR: one input per refusal branch (spaced, full-width digits, None)
- `test_account_passwords.py::test_who_may_add_whom`, 5 to 3: exhaustive variants: kept admin->ADMIN refused, master->ADMIN allowed (only master adds an admin) and professor refused; admin->MASTER_ADMIN is the same rank >= ADMIN branch, admin adding below is test_a_generated_temporary_password_is_answered_once_and_never_logged
- `test_auth_library_swap.py::test_every_stored_passlib_hash_still_verifies`, 4 to 3: exhaustive variants: the exactly-72-byte hash dropped; the 72-byte cut is held by the over72 case and test_a_long_password_set_before_the_swap_still_signs_in_as_it_always_did
- `test_auth_limitations.py::test_a_microsoft_or_yahoo_sign_in_run_again_sets_the_first_password`, 2 to 1: exhaustive variants: provider cut to MICROSOFT; the door runs the one oidc_sign_in.prove path and Yahoo's own verification is test_oidc_sign_in.py; Google's is test_account_passwords.py
- `test_auth_roster_standing.py::test_an_admin_cannot_bar_or_readdress_a_peer_admins_roster_entry`, 4 to 3: exhaustive variants: REJECTED and SUSPENDED take the same status branch of update_roster_entry; kept DELETE, one status change and the readdress
- `test_identity_masking.py::test_no_surface_built_from_the_registry_prints_a_full_number`, 2 to 1: vacuous case: the artisan row holds no full Aadhaar number (only fingerprint and last four), so the AADHAAR case cannot fail; PEHCHAN kept
- `test_oidc_sign_in.py::test_a_yahoo_address_needs_email_verified`, 4 to 2: same decision as DR: kept None and "false"
- `test_oidc_sign_in.py::test_an_algorithm_outside_rs256_and_es256_is_refused_before_any_key_is_read`, 3 to 2: identical twin kept identical: app.schemas.auth differs between the portals, so the DR decision is applied rather than deleting the FR copy
- `test_provider_secret_hygiene.py::test_no_provider_call_carries_its_key_in_the_url`, 5 to 2: same decision as DR: gemini and whisper kept
- `test_provider_secret_hygiene.py::test_redact_secrets_blanks_a_credential_in_a_query_string`, 4 to 2: same decision as DR: access_token and X-Amz-Signature kept
- `test_two_factor.py::test_admin_reset_follows_the_manage_user_rule`, 5 to 3: exhaustive variants: kept MASTER_ADMIN over ADMIN allowed (master branch, row wiped), ADMIN over ADMIN refused (equal tier) and PROFESSOR refused (highest non-admin); ADMIN over RESEARCHER allowed is test_an_administrators_reset_clears_the_lock, RESEARCHER is the same non-admin refusal as PROFESSOR
- `test_two_factor.py::test_microsoft_and_yahoo_sign_in_are_challenged`, 2 to 1: same decision as DR: one OIDC provider through login_with_oidc; Microsoft kept

Helpers removed with their last user:

- `test_aadhaar_fingerprint.py`: `BACKEND,DROP_MIGRATION`: constants lost their last user
- `test_user_identity_cache.py`: `BACKEND_ROOT,_CountingUsers.query_count,_Identity.get_many`: helpers lost their last user (get_many had none already)

Kept although slow:

- `test_account_security_review.py::test_an_unknown_address_answers_exactly_as_a_real_one_does`: ~3 s each: 11 attempts per address against the fixed-cost decoy hash are the assertion; two separate doors
- `test_auth_library_swap.py::test_every_stored_passlib_hash_still_verifies`: the stored hashes are cost 12 by construction (3 bcrypt checks per case), so the lower conftest rounds do not speed it up; each kept case is a different stored-hash shape

### Permissions, access gate, rosters and privacy

Cases cut:

- `test_access_roster_admin.py::test_the_queue_is_admin_only`, 1 to 1: loop variants: require_admin is is_admin; PROFESSOR (highest below ADMIN) kept
- `test_access_roster_gate.py::test_only_an_active_row_admits`, 3 to 2: exhaustive variants: assert_access_admitted is one == ACTIVE comparison; PENDING (not barred) and SUSPENDED (barred) kept; REJECTED is refused on the Google path in test_a_rejected_person_does_not_re_queue
- `test_access_roster_grandfathering.py::test_every_pre_existing_account_can_still_sign_in`, 6 to 2: exhaustive variants: the back-fill is one generic INSERT-SELECT over every User row; MASTER_ADMIN is gate-exempt so its case never read the row; ADMIN (who admits the rest) and CROWDSOURCE_VOLUNTEER (lowest) kept; every role's tier is still checked by test_the_grandfathered_tier_is_the_accounts_own_role; about 6.4 s of per-case fixture setup removed
- `test_app_url_guard.py::test_production_refuses_to_boot_on_a_local_or_plain_http_app_url`, 8 to 4: same decision as DR (config.py differs and is not pinned, so the FR copy stays); one URL per branch
- `test_content_admin_parity.py::test_the_server_set_is_the_three_admin_tiers_and_is_admin_is_not_widened`, 1 to 1: loop variants: 4 lower roles cut to PROFESSOR (highest outside the set); the set equality cited by docs/PERMISSIONS.md:257 is kept
- `test_permission_matrix.py::test_a_form_with_no_recorded_author_is_edited_by_a_content_admin_alone`, 8 to 2: exhaustive variants: the no-author branch is one guard (may_change_form) plus the inline check in PATCH /questionnaires; one route of each kept
- `test_permission_matrix.py::test_a_volunteer_may_not_open_an_interview_for_an_artisan_set_that_has_none`, 2 to 1: same decision as DR: FIELD_CONTRIBUTOR kept
- `test_permission_matrix.py::test_admins_create_update_and_delete`, 4 to 2: same decision as DR: ADMIN kept, MASTER_ADMIN dropped
- `test_permission_matrix.py::test_another_questionnaire_manager_is_refused_the_edit`, 32 to 8: exhaustive variants: PROFESSOR kept on all 8 edit routes
- `test_permission_matrix.py::test_editing_is_narrower_than_reviewing_below_professor`, 1 to 1: same decision as DR: loop cut to RESEARCHER
- `test_permission_matrix.py::test_no_role_below_the_content_admins_deletes`, 52 to 13: exhaustive variants: 4 tiers cut to PROFESSOR (highest FR tier below the content admins); all 13 routes kept
- `test_permission_matrix.py::test_no_role_below_the_content_admins_deletes_a_session_or_a_take`, 12 to 3: exhaustive variants: PROFESSOR kept for all 3 calls
- `test_permission_matrix.py::test_nobody_below_a_questionnaire_manager_reaches_a_workbook_route`, 9 to 3: exhaustive variants: RESEARCHER (highest below the PROFESSOR floor) kept on all 3 routes
- `test_permission_matrix.py::test_nobody_else_deletes_from_a_form`, 12 to 3: exhaustive variants: PROFESSOR (highest non-admin questionnaire manager) kept; all 3 routes kept, including DELETE /questionnaire/questions/x1 (FR equivalent of the DR row the coordinator asked to keep; FR has no deactivate-section row)
- `test_permission_matrix.py::test_nobody_else_edits_a_comment`, 3 to 1: same decision as DR: MASTER_ADMIN kept
- `test_permission_matrix.py::test_the_author_and_a_content_admin_reupload_the_workbook_and_nobody_else`, 1 to 1: loop variants: allowed side cut to MINISTRY_ADMIN (set member with no rank), refused side to PROFESSOR
- `test_permission_matrix.py::test_the_two_bottom_tiers_cannot_open_a_new_record`, 8 to 4: same decision as DR: FIELD_CONTRIBUTOR (highest below RESEARCHER) kept on every create route

Helpers removed with their last user:

- `test_permission_matrix.py`: `ALL_ROLES CONTENT_ADMINS`: constants lost their last user

Kept although slow:

- `test_access_roster_grandfathering.py`: cited by migration 20260816120000_access_roster_signin_gate as the lock-out guard (KEEP 2)

### Designers, workshops and outcomes

Deleted tests:

`test_session_details_version_db.py`

- `test_a_stale_edit_of_another_field_is_refused_only_on_the_field_it_changes`: same decision as DR: first half of test_record_by_follows_the_session_and_a_stale_switch_is_refused_only_on_record_by

`test_workshop_can_record.py`

- `test_recordable_matches_the_write_gate_for_a_researcher`: same rule as test_each_flag_agrees_with_resolve_workshop_access, which checks every id against the write gate itself; the rest is a query-count (performance) assertion

`test_workshop_inference.py`

- `test_no_evidence_anywhere_is_reported_as_such_and_never_guessed`: same decision as DR: same no-evidence return of decide() as test_a_record_captured_after_the_workshop_ended_stays_unmapped

`test_workshop_type_vocabulary.py`

- `test_omitting_the_kind_on_a_correction_leaves_the_stored_one_alone`: library behaviour: a None default and model_dump(exclude_unset=True); it drives no route

### Stages, custom sections, ratings, reviews and tasks

Deleted tests:

`test_process_step_authorization.py`

- `test_a_stranger_cannot_delete_one_step_through_the_form_either`: same refusal: test_a_refused_step_deletion_does_not_leave_the_field_half_saved deletes one step as a stranger and checks the steps survive (FR has no refusal-revision file, so that test stays here)

`test_review_feedback_loop.py`

- `test_approving_a_record_approves_its_files_but_a_late_file_waits_for_an_admin`: same cascade in test_review_media_cascade.py: test_the_ladder_and_the_late_rule_hold_for_files_too (late file waits, admin clears it) and test_files_of_other_records_stay_where_they_are
- `test_a_file_approved_with_its_record_obeys_the_ladder_and_is_logged`: same rule in test_review_media_cascade.py::test_the_ladder_and_the_late_rule_hold_for_files_too; the media log rows and reviewer are read back from Postgres in test_review_media_cascade_sql_db.py

`test_review_media_cascade.py`

- `test_approving_a_record_approves_its_pending_files_with_the_same_reviewer_and_moment`: same cascade on a real database: test_review_media_cascade_sql_db.py approves three files and reads status, reviewer, moment and log rows back
- `test_a_file_uploaded_after_the_approval_stays_pending`: cannot fail: the file is appended after the approval call and nothing runs before the assertion
- `test_a_failure_part_way_leaves_the_record_and_every_file_as_they_were`: same atomicity on a real transaction: test_review_media_cascade_sql_db.py fails the file write and reads the record, files and log back unchanged; the fake transaction rolled back writes made outside it too, so it could not catch the real bug

`test_task_authority.py`

- `test_a_demoted_creator_still_may_not_move_their_old_task_onto_themselves`: same refusal branch (creator who is no longer a content admin) as test_task_review.py::test_a_demoted_task_creator_may_not_approve_submitted_work, which holds it at the edge (a PROFESSOR creator)
- `test_a_demoted_creator_loses_the_managers_authority_over_their_old_task`: same refusal branch: three bodies reach the one else-branch before any field is read; held by test_task_review.py::test_a_demoted_task_creator_may_not_approve_submitted_work

`test_task_review.py`

- `test_an_assignees_mark_done_lands_in_review_and_the_response_says_so`: same transition in test_task_authority.py::test_an_assignee_may_finish_their_own_task_but_still_may_not_cancel_it (stored and answered SUBMITTED); the rest was the status label

Cases cut:

- `test_review_edit_authority.py::test_a_reviewer_below_professor_is_refused_before_anything_is_written`, 2 to 1: exhaustive variants (same cut as DR): kept RESEARCHER, the highest rank below the PROFESSOR floor
- `test_review_edit_authority.py::test_the_edit_route_admits_exactly_who_may_edit_others_work`, 36 to 2: exhaustive variants (same cut as DR): 6 x 6 role matrix cut to PROFESSOR over RESEARCHER (lowest allowed) and the MASTER_ADMIN bypass; refusals at the floor and between peers are the two tests below it
- `test_review_media_cascade.py::test_rejecting_a_record_moves_no_file`, 2 to 1: exhaustive variants: with and without a reason reach the same reject path; the reasonless old client is test_review_feedback_loop.py::test_an_older_client_rejecting_with_no_reason_still_rejects
- `test_review_pending_paging.py::test_out_of_range_paging_is_refused`, 3 to 1: exhaustive variants: kept the page-size ceiling (the bound on one read); page=0 is the framework's ge=1 and an unknown record type only narrows a listing
- `test_task_authority.py::test_a_non_admin_cannot_create_a_task_at_all_so_the_lifted_ban_reaches_nobody_below_admin`, 4 to 1: exhaustive variants: four non-admin roles cut to PROFESSOR, the highest one refused
- `test_task_authority.py::test_the_tier_rule_for_assigning_to_OTHER_people_is_untouched`, 6 to 2: exhaustive variants: six assignee roles cut to PROFESSOR (highest an admin may assign) and ADMIN (lowest refused to an admin, allowed to the master admin)
- `test_task_review.py::test_a_manager_may_send_submitted_work_back`, 2 to 1: exhaustive variants: OPEN and IN_PROGRESS are one send-back write; kept OPEN
- `test_task_review.py::test_an_admin_approves_a_submitted_task`, 2 to 1: exhaustive variants: ADMIN and MASTER_ADMIN both take the manager branch; kept ADMIN, the lowest manager
- `test_task_review.py::test_an_assignee_cannot_touch_the_status_of_an_approved_task`, 4 to 2: exhaustive variants: kept a reopen (OPEN) and the replayed DONE, which would otherwise move an approved task back under review

Helpers removed with their last user:

- `test_review_media_cascade.py`: `_Table.fail_on_update`: lost its last user with the failure test

### Annual plan, sanction orders, ministry exports, badges, digests, notifications and usage

Deleted tests:

`test_notifications_api.py`

- `test_an_account_that_gets_no_summary_cannot_switch_it`: same refusal and state at two layers: test_weekly_digest_db.py::test_a_summary_is_its_owners_alone_and_the_switch_is_for_authorities sends the same PUT and GET as a RESEARCHER against the real route and database

`test_public_census.py`

- `test_the_census_asks_for_no_token`: same decision as DR; its _mounted_routes helper and the iter_route_contexts import went with it
- `test_every_published_count_is_a_plain_integer`: same decision as DR
- `test_the_public_figure_is_the_approved_one_and_crafts_count_whole`: the fake count ignores the where clause, so the approved filter it names is never exercised (mock-only); the recordsPublished key is held by the frozen-shape test

`test_weekly_digest_db.py`

- `test_the_kill_switch_writes_nothing`: same decision as DR: trivial early return on the switch; not in a KEEP group

Cases cut:

- `test_badges.py::test_each_member_is_its_old_body_exactly_when_its_guard_admits_the_caller`, 6 to 2: same decision as DR: FR's one guard is is_admin; six roles cut to PROFESSOR (highest refused) and ADMIN (lowest allowed)
- `test_mailer.py::test_reserved_addresses_are_recognised`, 3 to 2: same decision as DR

### Record writes, provenance, references and rich text

Deleted files:

- `test_measurement_marker_box_map.py`: source-text: regex reads of android MainActivity.kt and frontend ToolForm.tsx / recordPayloads.ts; the server refusal it guards stays in test_measurement_provenance.py::test_a_method_naming_a_column_that_is_not_a_documented_dimension_is_refused_by_name (3 cases)

Deleted tests:

`test_measurement_provenance.py`

- `test_a_confidence_off_the_scale_is_dropped_and_never_clamped`: same helper reached through the public schema path in test_a_confidence_the_scale_does_not_have_is_refused_but_an_absent_one_is_not and provenance_of_marker in test_a_client_cannot_store_a_confidence_the_scale_does_not_have
- `test_a_boolean_confidence_is_not_a_confidence_of_one`: True covered through the schema in test_a_confidence_the_scale_does_not_have_is_refused_but_an_absent_one_is_not and through provenance_of_marker in test_a_client_cannot_store_a_confidence_the_scale_does_not_have
- `test_nan_and_infinity_are_not_confidences`: nan and inf covered through the schema in test_a_confidence_the_scale_does_not_have_is_refused_but_an_absent_one_is_not
- `test_a_provenance_cannot_be_edited_after_the_fact`: library behaviour: frozen dataclass raises FrozenInstanceError
- `test_no_code_path_anywhere_in_this_backend_can_set_the_calibrated_flag_true`: source-text AST scan of backend/app

`test_record_patch_clearing.py`

- `test_clearing_a_populated_field_is_still_refused_for_a_non_author`: same rule as test_record_edit_access.py::test_a_contributor_clearing_a_filled_field_is_still_refused

`test_record_rich_text_cell.py`

- `test_paragraphs_lists_and_tables_flatten_like_the_clients_to_plain`: hand-coded copy of shared vector row 'headings, marks, lists, a table and images' through rich_text.py, byte-identical in both portals and read against the vectors by DR test_rich_text.py; cell's own None/strip/str handling stays in test_plain_text_and_brace_led_prose_are_left_alone

Cases cut:

- `test_measurement_provenance.py::test_a_method_this_server_does_not_know_is_refused_and_a_lower_case_typed_is_not_typed`, 1 to 1: loop variants: PHOTO and GUESS take one unknown-value branch; GUESS dropped
- `test_record_client_key_replay.py::test_the_update_schemas_refuse_a_key_outright`, 1 to 1: loop variants: six Update schemas share one APIModel extra=forbid config; cut to WorkshopUpdate and ProductUpdate, the pair DR keeps
- `test_record_completeness.py::test_the_filter_agrees_with_the_meter_row_for_row`, 15 to 3: exhaustive variants: stacked KINDS x MODES matrix cut to the same literal list as DR (every mode, artisan for required rules, product for every check type); test_the_clauses_run_on_postgres still runs every kind's clauses on real Postgres
- `test_record_edit_routes_db.py::test_view_access_removes_nothing_even_when_the_request_is_refused`, 2 to 1: exhaustive variants: the VIEW refusal is raised by the record edit guard before any v2-specific path, so v2 on and off take one branch; kept v2 on (the default)
- `test_record_number_bounds.py::test_a_negative_product_measurement_is_refused_by_name`, 5 to 2: exhaustive variants: introspected list of every ge-bounded column (could not catch a dropped bound) cut to the literal pair DR keeps, lengthInches and sellingPrice
- `test_record_patch_clearing.py::test_an_explicit_null_on_a_record_patch_actually_clears_the_column`, 43 to 4: exhaustive variants: computed route x every _CLEARABLE_COLUMNS entry cut to one literal column per route, same columns as DR; ids kept in the name.column form

Helpers removed with their last user:

- `test_measurement_provenance.py`: `gemini fixture, _Response, BACKEND, ai/ast/dataclasses/math/Path imports`: dead fixture (baseline static_check finding) and helpers that lost their last user
- `test_record_number_bounds.py`: `_bounded_measures`: lost its last user
- `test_record_patch_clearing.py`: `_record_cases`: lost its last user
- `test_record_rich_text_cell.py`: `_doc, json import`: lost their last user

### Platform: idempotency, rate limits, proxies, request contract, releases and tool links

Deleted files:

- `test_env_file.py`: FR copy of byte-identical backend-common code (app.core.env_file pinned); DR decision applies: outside every KEEP group (2 cases)

Deleted tests:

`test_artisan_form_contract.py`

- `test_both_schemas_take_the_key_bounded_and_optional`: framework behaviour: Pydantic bounds on formContract; both schemas taking the key is exercised by the create and edit route tests in this file
- `test_a_review_edit_cannot_carry_the_key`: trivial constant: asserts membership of a literal set

`test_blank_names_derived_api.py`

- `test_no_name_and_no_link_is_a_readable_422`: same refusal as test_request_validation_errors.py::test_a_tool_with_neither_names_nor_links_names_every_missing_choice without a database; the real app's 422 handler is still driven by test_a_blank_toolkit_name_is_a_labelled_422_that_logs_the_path_and_not_the_value

`test_data_status_containers.py`

- `test_every_container_lookup_resolves_against_visibility_not_status`: source-text read: parses data_browser.py with ast
- `test_the_readable_scope_drops_the_status_filter`: internal helper: Scope.readable is exercised through _list_level by test_a_status_filter_never_hides_the_container_itself (seen == [VISIBLE])

`test_idempotency_key.py`

- `test_end_to_end_a_lost_answer_replayed_from_the_outbox_files_one_record_with_its_media`: same replay as test_a_repeat_returns_the_same_record_and_writes_no_duplicate (201, replayed header, one record); the media route is the test's own fake
- `test_the_same_key_for_a_different_body_is_refused`: same different-body refusal as test_a_replay_whose_bytes_drifted_is_flagged_as_a_key_reuse_and_writes_nothing, which also checks the key-reused code the client reads; DR keeps its copy, having no drifted-bytes test

`test_location_stated_address.py`

- `test_a_state_without_a_district_is_not_half_an_answer`: same refusal as test_android_location_compat.py::test_a_location_with_no_district_in_either_place_is_still_refused (state, no district), which also checks the message through the real create models

`test_rate_limit_identity_trust.py`

- `test_a_viewer_supplied_forwarded_prefix_does_not_change_the_identity`: counting from the right behind our proxies is held by test_forwarded_client_trust.py::test_behind_our_proxies_the_client_is_counted_from_the_right and ::test_the_cloudfront_hop_is_believed_only_with_the_origin_secret
- `test_a_viewer_cannot_spend_another_address_bucket`: same leftmost-entry-ignored rule as test_forwarded_client_trust.py::test_behind_our_proxies_the_client_is_counted_from_the_right

`test_request_validation_errors.py`

- `test_a_blank_optional_string_becomes_none`: same blank-to-null rule as test_a_blank_remark_on_patch_is_an_explicit_clear on the real ToolUpdate
- `test_extra_keys_are_still_forbidden`: extra keys refused is asserted by test_the_handler_answers_with_the_human_shape_and_logs_paths_not_values (body.bogus extra_forbidden) and on the real ToolCreate by test_blank_names_derived_api.py
- `test_the_0_0_2_android_tool_body_validates_with_blank_names`: same 0.0.2 Android body as test_blank_names_derived_api.py::test_the_android_0_0_2_tool_body_with_blank_names_saves_and_derives_them, which posts it to the route and gets a 201
- `test_a_malformed_json_body_is_one_readable_sentence`: copy/wording: asserts the sentence; the handler's shape and privacy are held by test_the_handler_answers_with_the_human_shape_and_logs_paths_not_values

`test_tool_craft_links.py`

- `test_linking_a_strangers_artisan_is_refused_for_a_caller_with_no_standing`: same foreign-artisan 403 branch as test_adding_a_new_foreign_artisan_is_still_refused, at the edge (one link already held); same cut as DR test_tool_link_lists.py
- `test_the_migration_is_additive_and_touches_no_existing_table`: source-text read of an applied 2026-09-15 migration
- `test_the_migration_backfills_every_tool_that_already_names_a_craft`: source-text read of an applied 2026-09-15 migration

`test_web_capture.py`

- `test_a_section_take_or_a_foreign_question_answers_nothing`: no-match default of clip_question_id; a section take filling nothing is held by test_apply_transcripts_fills_only_the_empty_answers and unmatched captions by test_m20_a_clip_is_placed_by_its_link_never_by_its_position
- `test_the_migration_is_additive_and_matches_the_schema`: source-text read of an applied 2026-10-20 migration and of schema.prisma

Cases cut:

- `test_android_location_compat.py::test_a_location_with_no_district_in_either_place_is_still_refused`, 1 to 1: exhaustive variants: same CREATE_MODELS loop cut from 5 models to 2
- `test_android_location_compat.py::test_a_phone_that_sends_district_only_in_metadata_can_still_create_records`, 1 to 1: exhaustive variants: loop over 5 create models (all wire the one require_location) cut to ArtisanCreate and QuestionnaireInterviewCreate
- `test_app_release_version_code.py::test_the_version_code_is_stored_as_sent`, 3 to 1: exhaustive variants: each case gets a fresh fake store and the route copies the field with no branch; one case kept
- `test_request_validation_errors.py::test_a_blank_required_string_still_fails_as_empty`, 3 to 1: exhaustive variants: three whitespace spellings of one strip branch; whitespace-only kept
- `test_web_proxy_viewer_address.py::test_a_forged_or_malformed_address_is_never_believed`, 7 to 3: exhaustive variants: 7 cases over 3 branches of trusted_viewer_address; kept secret header missing, secret short by one character, right secret with a list for an address

Helpers removed with their last user:

- `test_idempotency_key.py`: `_app`: the /api/auth/login route inside the helper app has no remaining caller
- `test_tool_craft_links.py`: `_migration_sql, BACKEND`: lost their last users; re and pathlib imports removed

Kept although slow:

- `test_forwarded_client_trust.py`: 5.8 s DR / 2.8 s FR in the int tsv is the failing-first job relaunching pytest twice for the 6 proofs; the file runs in 0.01 s; the 6 failing_first functions and the counted-from-the-right happy path stay

### AI features, dictation, transcript insights and media access

Deleted tests:

`test_ai_provider_replies.py`

- `test_a_text_verb_moves_to_the_fallback_gemini_model_on_404`: same decision as DR

`test_media_derivation.py`

- `test_completion_resolves_the_original_before_it_writes_anything`: same decision as DR

`test_stt_providers.py`

- `test_elevenlabs_falls_back_to_scribe_v2_when_scribe_v3_refuses_the_request`: same decision as DR
- `test_a_second_refusal_is_a_real_failure`: same decision as DR

`test_transcription_service_portal.py`

- `test_a_missing_settings_row_reads_as_paused_and_a_row_can_unpause`: same decision as DR
- `test_an_artisans_answer_covers_every_recording_of_them`: same assertion is the second half of test_an_artisan_switching_off_stops_the_send_and_switching_on_allows_it

Cases cut:

- `test_ai_provider_replies.py::test_version_cost_and_badges_follow_one_admin_rule`, 4 to 2: exhaustive variants: cut to MINISTRY_ADMIN sees, RESEARCHER does not
- `test_failed_job_supersede_db.py::test_a_new_job_reuses_the_newest_failure_and_completing_it_leaves_no_failure`, 5 to 1: same decision as DR
- `test_media_derivation.py::test_a_provenance_that_does_not_say_how_the_copy_was_made_is_refused`, 3 to 2: same decision as DR (byte-identical twin; routes.media and records differ, not pinned)
- `test_media_file_missing.py::test_a_head_that_storage_refuses_or_cannot_find_reads_as_a_missing_file`, 3 to 2: same decision as DR (byte-identical twin; routes.media and s3 differ, not pinned)
- `test_media_storage_private.py::test_presign_parts_refuses_unbounded_or_invalid_part_lists`, 4 to 2: same decision as DR
- `test_media_storage_private.py::test_script_capable_types_cannot_be_presigned`, 13 to 3: exhaustive variants: FR's only deny-list test; cut to text/html, image/svg+xml and upper-case text/xml with parameters (media_mime.py is pinned in backend-common and tested in DR)
- `test_media_storage_private.py::test_v2_presign_refuses_a_browser_executable_content_type`, 4 to 1: same decision as DR
- `test_model_artifact_download.py::test_a_path_outside_the_pinned_files_is_never_served`, 3 to 2: same decision as DR
- `test_model_artifact_download.py::test_bytes_that_do_not_match_the_pin_are_refused_before_the_body`, 3 to 1: same decision as DR
- `test_provision_model_artifacts.py::test_fetched_bytes_that_do_not_match_the_pin_are_refused_and_never_go_live`, 2 to 1: same decision as DR (byte-identical twin; provision_model_artifacts differs and is not pinned)
- `test_transcript_insights.py::test_a_refused_key_or_request_closes_the_job_without_retrying`, 3 to 2: same decision as DR: 413 maps to the same REQUEST_REFUSED as 400

Helpers removed with their last user:

- `test_ai_provider_replies.py`: `_Response`: lost its last user

Kept although slow:

- `test_failed_job_supersede_db.py::test_the_cleanup_script_removes_only_superseded_failures_and_is_idempotent`: same as DR
- `test_paid_ai_allowance_db.py::test_the_counters_live_in_the_database_and_survive_a_restart`: failing_first proof in FR too; app.core.db differs so the FR copy stays

### Data explorer, data report routes, datasets, search and exports

Deleted files:

- `test_data_explorer_memory.py`: FR copy of a byte-identical test of pinned transcription code (app.api.routes.data_explorer); DR copy runs (12 cases)
- `test_data_explorer_reach.py`: byte-identical FR copy; after the DR cuts its one test hands reach.workshop_totals a fake browser and runs only code pinned in shared/transcription.sha256, and FR's own path (the real data_browser, which has no _live) is proved by test_data_explorer_reach_db.py::test_every_by_workshop_folder_counts_what_its_zip_walk_holds through GET /api/data/tree (5 cases)
- `test_data_explorer_round5.py`: FR copy of a byte-identical test of pinned transcription code (counts.py); DR copy runs (8 cases)
- `test_data_transcripts_docx.py`: FR copy of a byte-identical test of pinned transcription code (data_explorer route, transcript_export, transcript_pipeline, render); DR copy runs (3 cases)
- `test_data_transcripts_paging.py`: FR copy of a byte-identical test of pinned transcription code (app.api.routes.data_explorer); DR copy runs (3 cases)

Deleted tests:

`test_data_explorer_db.py`

- `test_a_folder_listing_and_its_zip_walk_cost_the_same_statements_at_any_size`: query-count check (performance), banned kind
- `test_a_folder_transcript_zip_costs_the_same_statements_at_any_size`: query-count check (performance), banned kind; zip contents covered by test_data_explorer_units.py::test_folder_transcript_zip_writes_each_format_and_skips_unreadable_ones
- `test_a_large_folder_manifest_stays_within_a_memory_bound`: memory bound (performance), banned kind; a whole streamed manifest is covered by test_manifest_stream.py::test_a_manifest_larger_than_one_chunk_is_whole
- `test_browse_by_type_pages_and_searches_every_row`: same rule at the DB layer as test_data_explorer_units.py::test_browse_pages_flag_a_cut_list_and_search_every_row (envelope, removedAt, every word)
- `test_table_search_finds_a_row_past_the_preview_and_a_sheet_downloads_as_csv`: same rules as test_data_explorer_units.py::test_table_search_matches_every_word_across_all_rows_not_the_preview and ::test_a_sheet_downloads_as_csv_with_a_bom_in_bounded_chunks; paging in test_data_report_paging.py

`test_data_explorer_memory_db.py`

- `test_a_second_visit_counts_what_arrived_since_the_first`: new-since-last-visit badge, display only; not a kept kind
- `test_the_waveform_is_made_once_and_only_for_sound`: waveform caching (performance) of a display feature
- `test_the_workshop_overview_counts_coverage_and_costs_the_same_at_any_size`: query-count check (performance); overview numbers covered by test_data_overview.py::test_the_overview_counts_every_artisan_and_section
- `test_tree_counts_and_capture_times_cost_the_same_at_any_size`: query-count check (performance); grouped counts covered by the DR copy of test_data_explorer_round5.py::test_type_folders_count_with_one_grouped_query (same pinned counts.py)

`test_data_explorer_reach_db.py`

- `test_a_craft_listing_costs_the_same_with_two_or_eight_artisans`: query-count check (performance)

`test_data_explorer_round4.py`

- `test_search_numbers_each_match_by_its_place_in_the_whole_sheet`: row numbers covered by test_data_report_paging.py::test_a_search_pages_to_its_last_match
- `test_each_section_links_to_the_sitting_that_answered_it`: link hrefs covered by test_data_overview.py::test_the_overview_counts_every_artisan_and_section
- `test_asking_for_clear_voices_queues_one_job_or_says_no`: the gate is test_clear_voices_is_offered_only_when_switched_on_keyed_and_consented; the rest asserts a fake enqueue was called
- `test_the_isolated_copy_is_signed_inline_or_is_a_404`: mock-only: asserts the signer was called with the key
- `test_peaks_say_whether_an_isolated_copy_exists`: trivial response shape of a display endpoint

`test_data_explorer_round6.py`

- `test_a_refused_thumbnail_is_not_rendered_again_while_storage_refuses`: render-count check (performance); the 0.0.16 fallback is kept in test_a_thumbnail_that_cannot_be_stored_falls_back_to_the_original
- `test_ensure_thumbnail_still_hands_back_the_rendered_bytes_when_storage_refuses`: same fallback as test_a_thumbnail_that_cannot_be_stored_falls_back_to_the_original
- `test_a_stored_thumbnail_redirects_to_itself`: happy path of a display thumbnail; mock signer
- `test_the_refused_thumbnail_memory_is_capped_and_expires`: memory bound (performance)
- `test_one_storage_client_serves_every_call_and_thread`: client reuse (performance)
- `test_storage_calls_do_not_grow_memory`: memory bound (performance)

`test_data_explorer_sort_db.py`

- `test_browse_and_record_media_sort_in_the_database_across_pages`: display ordering; the database order clauses are test_data_explorer_sort_units.py::test_browse_orders_in_the_database_with_a_stable_tail and paging without repeats is ::test_paging_a_sorted_list_never_repeats_or_skips

`test_data_overview.py`

- `test_a_folder_below_the_workshop_has_no_overview`: trivial 404 branch of a dashboard

`test_data_report_options.py`

- `test_parse_reads_every_option_and_refuses_nonsense`: same refusal at the route in test_unknown_options_are_a_422_and_an_empty_pick_is_a_404; parsing is exercised by test_the_xlsx_follows_the_options_and_reuses_one_build

`test_dataset_api.py`

- `test_the_stream_walks_by_keyset_and_never_by_offset`: query shape (keyset vs offset) is performance; every row reaching the stream is test_ndjson_emits_one_complete_record_per_line_and_declares_the_total

`test_search_unified.py`

- `test_build_sql_applies_the_scope_in_every_list`: asserts the text of generated SQL for the design-workshop audience predicate; every FR index row is written with audience ALL (search_index.py), so the predicate cannot narrow anything in this portal

Cases cut:

- `test_data_explorer_sort_db.py::test_every_tree_sort_key_orders_the_whole_folder_across_pages`, 1 to 1: exhaustive variants: 11 tree sort cases cut to 3 (name asc, the default with case folding and folders first; recorded desc, the created-date fallback; duration asc, missing values last); the paging across cursor pages without repeats is the kept rule. No test orders size, type, added, modified or name descending any more: display ordering, not a kept kind
- `test_data_explorer_sort_db.py::test_transcripts_list_sorts_before_it_pages`, 1 to 1: exhaustive variants: 3 sorts cut to 2 (name desc, duration desc with missing values)
- `test_search_unified.py::test_an_unknown_sort_is_422`, 1 to 1: exhaustive variants: 4 bad sorts in the loop cut to a bad direction and an unknown key

Helpers removed with their last user:

- `test_data_explorer_db.py`: `count_statements, _Count`: local helpers lost their last user
- `test_data_explorer_memory_db.py`: `_media`: lost its last user
- `test_data_explorer_memory_db.py`: `count_statements, _Count`: local helpers lost their last user
- `test_data_explorer_reach_db.py`: `count_statements, _Count`: local helpers lost their last user
- `test_data_explorer_round4.py`: `USER, _Jobs`: lost their last user

Kept although slow:

- `test_data_explorer_db.py::test_a_folder_of_more_than_five_hundred_pages_to_its_last_item`: same as DR

### Artisans, crafts, maps, geography and cross-portal

Deleted files:

- `test_cross_portal_shared_modules.py`: all six modules are pinned by shared/backend-common.sha256: sync_common --check holds each file to the manifest and peer_checkout.sh fails the backend job when the manifest differs from the other portal's (6 cases)
- `test_lgd_resolve.py`: FR copy of a byte-identical test of backend-common-pinned app/services/lgd.py (app.services __init__ is empty in both); not targeted, workflow-named, shared-parity or ALSO_COMPARED; the DR copy runs (2 cases)
- `test_map_point_keys.py`: parse_stated_key detail of the map drill-down key: no write, permission or contract; map_points and geography differ between portals so the same decision is made in both (1 cases)

Deleted tests:

`test_address_districts.py`

- `test_dissolved_district_is_not_guessed_at`: same refusal as test_unreconcilable_geocoder_value_raises_rather_than_writing_free_text (value not on the list raises)
- `test_district_without_a_state_asks_for_the_state_first`: variant of the district refusal kept in test_district_of_the_wrong_state_is_rejected_and_names_the_right_one; asserts wording
- `test_unknown_state_reports_the_state_not_the_district`: variant of the district refusal kept in test_district_of_the_wrong_state_is_rejected_and_names_the_right_one; asserts wording

`test_artisan_card_routes.py`

- `test_sheet_caps_at_two_hundred`: framework behaviour: Pydantic max_length on SheetIn
- `test_migration_holds_one_live_card_per_artisan_and_is_additive`: source-text regex over a committed, applied migration; the one-live-card index is proved on a real database by test_artisan_card_db.py::test_the_partial_index_refuses_a_second_live_card_but_not_a_revoked_one (ARTISAN_CARD_DB_TESTS=1 in the FR backend-integration job)

`test_artisan_duplicates_api.py`

- `test_the_check_body_refuses_unknown_keys_and_takes_the_aadhaar_in_the_body_only`: framework behaviour: Pydantic extra=forbid on DuplicateCheckIn; a typed Aadhaar in the body is driven by test_check_matches_a_typed_aadhaar_and_names_it_only_then

`test_craft_master.py`

- `test_the_list_holds_455_crafts_in_9_categories_and_36_sub_categories`: data-file counts: craft_master_list.json is pinned by shared/backend-common.sha256 and test_craft_catalogue_api.py::test_the_catalogue_is_the_whole_list_in_order_with_an_etag checks the 455 served in serial order
- `test_error_bodies_carry_a_code_and_the_agreed_sentence`: copy/wording; the CRAFT_IN_USE/CRAFT_EXISTS/CRAFT_NOT_IN_LIST codes are asserted at the routes by test_craft_catalogue_api.py
- `test_the_shared_file_is_the_pinned_one`: in-test digest pin duplicates test_the_sibling_portal_carries_the_same_file (CI sets SIBLING_REPO to the peer checkout) and, for 5 files, shared/backend-common.sha256

`test_craft_master_migration.py`

- `test_the_committed_migration_is_what_the_generator_writes`: generated-file currency, not an outcome: test_the_migrated_database_holds_the_list checks every crafted row the migration lands, test_the_migration_keeps_every_existing_craft its additivity

`test_cross_portal_cards.py`

- `test_matched_by_card_is_shared_and_the_module_matches_the_sibling`: constants (MATCHED_BY tuple) plus a byte compare of artisan_card.py, which shared/backend-common.sha256 already pins in both portals

`test_cross_portal_match.py`

- `test_a_batch_holds_at_most_one_hundred_items_and_nothing_extra`: framework behaviour: Pydantic max_length and extra=forbid on PeerMatch (same call as the FR sheet cap and dup-API unknown-keys deletions)

`test_cross_portal_search_caller.py`

- `test_the_shared_vocabulary_matches_the_contract`: constants snapshot of the backend-common-pinned cross_portal.py; the role refusal is driven by test_a_field_contributor_is_not_permitted_and_no_call_is_made and the item projection by test_cross_portal_search_peer.py::test_items_carry_only_the_projection*

`test_map_coverage.py`

- `test_unmatched_and_aliases_are_admin_only`: tests deps.require_admin directly, which the map coverage routes do not use (they depend on require_content_admin): exercises no route rule

`test_map_narrowing.py`

- `test_a_state_that_is_not_a_state_matches_nothing`: drill-down filter matching of a private helper (_pair_belongs): no write, permission or contract; the drill-down's permission wheres are separate

`test_map_points_folding.py`

- `test_neither_source_means_unplaced`: same no-guess rule at a lower layer: test_geography.py::test_no_state_means_unplaced_rather_than_a_guess and test_place_atlas.py::test_what_cannot_be_resolved_says_so

`test_shared_map_files.py`

- `test_the_shared_kotlin_matches_the_other_portal`: all five Kotlin files are pinned by shared/android-common.sha256 (sync_common --check plus the peer manifest compare); the unpinned blobs and texts stay

`test_standard_values.py`

- `test_every_write_route_applies_the_standard_values`: source-text test (counts _standardise calls in route source): banned kind
- `test_the_shared_files_match_their_pinned_digest`: in-repo digest pin: standard_values.json is pinned by shared/backend-common.sha256 and the vectors sit in shared/, which peer_checkout.sh compares with the peer; the sibling test the _about cites stays

`test_user_ai_keys.py`

- `test_a_database_hiccup_degrades_to_the_deployments_key`: second failure variant of the same fall-back: the undecryptable-key test keeps the key failure path and the row flag write

Cases cut:

- `test_artisan_card_photo_bounds.py::test_card_photo_read_is_bounded_by_the_stored_object_not_the_declared_size`, 2 to 1: exhaustive variants: the honest 40 MiB declaration dropped; the lying 1 KiB declaration over a 40 MiB object (the bound that matters) stays
- `test_craft_master.py::test_the_sibling_portal_carries_the_same_file`, 14 to 9: 5 files already held by shared/backend-common.sha256 (checked against the peer by peer_checkout.sh) dropped: craft_master_list.json, craft_master_aliases.json, map_crafts.py, sync_craft_master.py, gen_craft_master_sql.py
- `test_cross_portal_craft_feed.py::test_off_is_404_and_a_bad_bearer_or_nonce_is_401`, 1 to 1: loop variants 6 to 1: every peer route admits through the one cross_portal_peer._admit, whose bad-nonce edges test_cross_portal_search_peer.py::test_off_is_404_and_a_bad_token_or_nonce_is_401 holds; off-is-404 and the wrong bearer stay for the feed
- `test_cross_portal_search_caller.py::test_an_unknown_sort_is_422_and_nothing_is_asked`, 3 to 1: exhaustive variants: one refused sort shows the 422 and that nothing is asked; relevance:asc (valid key and direction, refused by the relevance rule) stays
- `test_naming.py::test_a_new_s3_key_is_ascii_whatever_the_client_named_the_file`, 1 to 1: loop variants 6 to 2: non-ASCII, path characters and over-long names are already asserted on make_object_key by test_a_non_ascii_leaf_is_impossible; the blank and reserved-name edges stay

Kept although slow:

- `test_map_crafts.py`: KEEP 2: the craft data migration leaves nothing to move and the seed loader never undoes an admin decision; the ~1.8 s setup is the real migrate-and-reseed against the database, not cuttable without rewriting the fixture

### Questionnaire

Deleted files:

- `test_questionnaire_seed_w4.py`: cross-corpus duplicate of test_questionnaire_seed.py: test_reseeding_the_fourth_instrument_changes_nothing is ::test_the_second_run_creates_nothing_updates_nothing_and_reorders_nothing on the W4 corpus, test_seeding_the_fourth_leaves_the_third_untouched is ::test_seeding_the_third_instrument_does_not_touch_the_second (seed_instrument scopes every read and write by instrument id); W4 is also seeded and re-run idempotently on a real database by test_w4_apply_db.py (2 cases)
- `test_questionnaire_workshop_binding.py`: same rule at two layers and a tautology: test_a_bound_workshop_resolves_to_its_own_instrument_and_not_the_default is test_questionnaire_scope.py::test_an_interview_create_at_a_bound_workshop_lands_on_that_workshops_instrument at the route; test_an_explicit_instrument_still_outranks_the_workshops_binding is test_questionnaire_scope.py::test_a_non_manager_may_not_override_a_bound_workshops_instrument (PROFESSOR's explicit W3 wins over the W2 binding); test_the_read_and_the_write_agree_for_the_same_workshop calls the same function twice and compares (3 cases)

Deleted tests:

`test_interview_workshop_scope.py`

- `test_a_workshop_outside_the_scope_does_not_leak_into_the_page`: list-filter semantics, not a permission: the read predicate (what the user may see) is guarded by test_the_scope_rides_the_read_predicate_rather_than_displacing_it, which also requires the workshop clause

`test_question_display_code.py`

- `test_the_backfill_renumbers_unread_mis_assigned_codes_and_keeps_referenced_ones`: one-shot data backfill (DO block) of migration 20261102090000_question_display_code, applied in production; the migration's live trigger stays guarded once by test_the_next_code_steps_past_a_code_the_instrument_already_holds

`test_questionnaire_consolidation.py`

- `test_answers_from_every_interview_the_artisan_belongs_to_are_present`: same decision as the DR twin: summary counts only; test_same_question_answered_differently_keeps_both_and_flags_the_conflict reads both interviews' answers back

`test_questionnaire_instruments_migration.py`

- `test_every_existing_section_question_and_interview_is_adopted_by_the_second_workshop_instrument`: one-shot data backfill of migration 20260913100000, applied in production; the migration stays guarded once by test_at_most_one_questionnaire_may_be_the_default, whose fixture executes the whole file
- `test_no_id_prompt_or_answer_is_rewritten_by_the_migration`: one-shot backfill of the same migration already applied to FR production; guarded once by test_at_most_one_questionnaire_may_be_the_default
- `test_the_old_global_uniques_are_gone_and_the_scoped_ones_refuse_a_duplicate`: schema state already applied in production and declared in schema.prisma; the migration stays guarded once by test_at_most_one_questionnaire_may_be_the_default
- `test_two_interviews_may_share_an_artisan_set_across_instruments_and_not_within_one`: asserts the (questionnaireId, artisanSetKey) unique that migration 20261025090000_questionnaire_v2 drops (DROP INDEX at line 155): a superseded state
- `test_running_the_migration_twice_changes_nothing`: prisma migrate deploy never re-runs an applied migration; one-shot migration guarded once by test_at_most_one_questionnaire_may_be_the_default
- `test_a_detached_workshop_is_not_re_attached_by_a_second_run`: re-run of an applied migration that prisma never repeats; guarded once by test_at_most_one_questionnaire_may_be_the_default
- `test_the_migration_succeeds_on_a_database_with_no_accounts`: every CI database shard runs migrate deploy on an empty database (no accounts) before the suite

`test_questionnaire_live_fixes.py`

- `test_m19_the_live_filter_applies_with_the_flag_off`: trivial helper with no flag branch (live_media_where ignores its flag), exercised through approve_record_media by test_m19_approving_an_interview_never_approves_a_removed_copy with the flag off
- `test_m8_the_consent_gate_reads_the_ledger_only`: source-text read plus a mock-call assertion; test_consent_gate.py::test_the_gate_against_the_ledger records grants and a refusal in the ledger and reads the gate's verdict change

`test_questionnaire_seed.py`

- `test_a_corpus_with_a_gap_in_its_sort_orders_is_refused`: validation variant asserting only the refusal message; refusal before any write is guarded by test_a_duplicate_code_in_the_corpus_is_refused_before_the_first_write

`test_questionnaire_v2_backfill.py`

- `test_undecided_takes_stay_pending_catch_up_files_late_clips_and_undo_restores_only_what_it_changed`: one-shot backfill already applied in production (run d23-2026-10-19) and QUESTIONNAIRE_V2 is on: the pre-flip catch-up and the needs-decision fixup are guarded no further; the live backfill stays guarded once by test_dry_run_apply_twice_and_undo

`test_questionnaire_v2_coverage.py`

- `test_a_grid_cell_counts_answered_questions_and_a_section_take_answers_them_all`: read-view count, not a security or data rule; grid coverage by section takes is asserted through coverage.grid by test_questionnaire_v2_fieldwork_scenarios.py::test_three_researchers_share_one_group_session_and_each_records_different_sections and test_questionnaire_v2_switch_on.py::test_m2_an_undecided_take_covers_nothing_and_a_retired_question_never_completes_a_section

`test_questionnaire_v2_fieldwork_scenarios.py`

- `test_three_researchers_each_start_their_own_session_the_same_day_and_nothing_is_counted_twice`: second happy path of the same record-a-session journey (separate sessions instead of one shared one); the journey stays covered by test_three_researchers_share_one_group_session_and_each_records_different_sections, and repeat/position counting by test_two_researchers_recording_the_same_section_at_once_wait_for_a_decision
- `test_an_answer_with_text_is_locked_to_its_author_the_session_lead_and_admins`: same rule at two layers: test_questionnaire_unify_db.py::test_the_lock_refuses_others_per_item_and_the_guests_answers_too asserts ANSWER_LOCKED per item, UNCHANGED, the lead and an admin editing, through the service

`test_questionnaire_v2_fix_round.py`

- `test_sha_only_is_a_dry_run_unless_applied`: mocked second guard of the one-shot v2 backfill (applied in production 2026-10-19, run d23-2026-10-19); the backfill stays guarded once by test_questionnaire_v2_backfill.py::test_dry_run_apply_twice_and_undo
- `test_apply_is_refused_while_clips_have_no_checksum`: mocked third guard of the same one-shot v2 backfill; guarded once by test_questionnaire_v2_backfill.py::test_dry_run_apply_twice_and_undo

`test_questionnaire_v2_shims.py`

- `test_the_title_is_never_used_to_place_a_clip`: source-text read (inspect.getsource of legacy_resolver.resolve); clip placement stays covered by test_an_old_clip_complete_becomes_a_recording_through_the_resolver

`test_questionnaire_workbook_import.py`

- `test_deleting_an_answered_question_retires_it`: same rule as test_h7_a_recorded_question_missing_from_the_sheet_is_retired_never_deleted (a missing answered question is retired, never deleted); legacy-response evidence stays covered by test_rewording_an_answered_question_creates_then_retires; the rest is report wording
- `test_h7_the_re_upload_runs_in_one_transaction`: mock-only: counts the fake's tx() entries; the fake hands back the same object inside and outside the block, so it cannot fail for a write outside the transaction

`test_questionnaire_workbook_routes.py`

- `test_a_docx_is_refused_on_its_name_before_the_body_is_touched`: refusal wording and status of a non-workbook; such a file cannot reach a write (parse_questionnaire_workbook refuses what openpyxl cannot read, and a sheet with no Question column is refused by test_questionnaire_xlsx.py::test_a_workbook_with_no_question_column_raises_QuestionnaireXlsxError); the body read is size-capped by test_an_oversized_workbook_is_a_413_that_names_the_limit

`test_reconcile_interview_set_keys.py`

- `test_two_sittings_on_two_instruments_are_not_even_reported_as_duplicates`: dead path in production: the pre-v2 consolidation; FR production holds v2 recordings since 2026-10-19, so --execute refuses before any write (guarded by test_execute_refuses_once_questionnaire_v2_rows_exist); the report wording of a dry run is copy
- `test_a_real_duplicate_on_one_instrument_is_still_consolidated`: dead path in production: the --execute fold can no longer run against FR production (v2 rows exist; refusal at scripts/reconcile_interview_set_keys.py:49 precedes every write), guarded by test_execute_refuses_once_questionnaire_v2_rows_exist
- `test_a_missing_instrument_raises_rather_than_folding_every_row_into_one_slot`: internal helper group_by_slot of the same dead consolidation path; production runs refuse before grouping writes anything

Helpers removed with their last user:

- `test_interview_workshop_scope.py`: `_ROWS, W_SECOND, W_THIRD`: lost their last user
- `test_question_display_code.py`: `MIGRATION`: lost its last user; pathlib and qv2_fixtures.seed imports dropped
- `test_questionnaire_instruments_migration.py`: `_statements, _rows, _row_hash, TABLES, W2`: lost their last users; hashlib and typing.Any imports dropped
- `test_questionnaire_v2_backfill.py`: `_clip`: lost its last user (the catch-up test)
- `test_questionnaire_v2_fix_round.py`: `_args, _Client, _wire`: lost their last users (the two backfill tests); argparse and typing.Any imports dropped with them
- `test_reconcile_interview_set_keys.py`: `_written_keys, _deleted_ids, W2`: lost their last users

Kept although slow:

- `test_questionnaire_unify_backfill.py::test_the_backfill_binds_every_workshop_and_shares_every_instrument`: 6.4 s + 1.1 s setup: workflow-named (checks.yml unify step) and the one guard of the unify migration and questionnaire_unify_check.py against real data; one function, nothing to cut without rewriting
- `test_questionnaire_v2_backfill.py::test_dry_run_apply_twice_and_undo`: 2.3 s: the one guard of the live v2 backfill (dry run writes nothing, approval gate, apply, apply twice is 0, undo) against FR's real data
- `test_questionnaire_v2_complete.py::test_twenty_concurrent_completes_for_overlapping_subjects_do_not_deadlock`: 2.4 s: the deadlock regression; 20 concurrent completes and the 19 expected decisions are one assertion, cutting the count is a rewrite
- `test_questionnaire_v2_fieldwork_scenarios.py::test_three_researchers_share_one_group_session_and_each_records_different_sections`: 1.8 s: the one happy path of the record-a-session journey over HTTP (join by code and key, takes, record, grid, CSV export)
- `test_questionnaire_v2_fieldwork_scenarios.py::test_two_researchers_recording_the_same_section_at_once_wait_for_a_decision`: 2.2 s: the key failure path (concurrent takes wait for a decision), the inbox names the other take, cross-session concurrency, KEEP_BOTH/KEEP_THIS/CONTINUATION positions; not asserted elsewhere
- `test_w4_apply_db.py::test_dry_run_plans_everything_and_writes_nothing_then_apply_is_idempotent`: 2.7 s: the one guard of the live w4_apply.py (dry run read-only, apply, re-run is a no-op, after-signin grants are re-run by design)

### Shared trees: transcription, data explorer units, field voices, questionnaire, archive

Deleted tests:

`test_consent_ledger.py`

- `test_the_migration_is_additive_and_safe_to_run_twice`: source-text read of a migration on main since 2026-10-19 and applied in production; it fails only if that shipped file is edited

`test_cross_portal_field_voices.py`

- `test_the_respondent_sections_questions_are_listed_with_their_numbers_scrubbed`: same rule at two layers: test_field_voices_units.py::test_a_take_that_answers_an_identity_question_is_listed_with_its_numbers_scrubbed, and the identity take of test_every_recording_with_a_transcript_and_a_craft_is_listed_with_only_the_legal_floor_scrubbed; saves one seeded world and refresh

`test_data_explorer_filters_units.py`

- `test_drop_empty_counts_hidden_and_keeps_a_selected_record_without_media_filters`: display: hidden-folder counts; test_data_explorer_filters_db.py::test_filters_narrow_the_tree_counts_contents_browse_tables_and_transcripts asserts hidden at the route
- `test_browse_where_maps_each_dimension_onto_each_record_type`: internal where-clause repr; the browse route with craftIds/statuses/recordTypes is driven in test_data_explorer_filters_db.py
- `test_search_wheres_narrow_every_record_kind`: same scope-kept narrowing as test_search_wheres_follow_record_types_and_has_transcript, which stays
- `test_new_filters_round_trip_and_are_named`: facet labels are copy; the round trip is test_as_query_round_trips
- `test_peer_rows_carry_the_portal_chip_and_the_remote_link`: portal chip label is copy; the remote href is asserted through peer.explore in test_peer_explore_states
- `test_record_types_limit_which_kinds_are_listed`: internal where-clause helper; browse with recordTypes and hasTranscript is driven at the route in test_data_explorer_filters_db.py::test_record_type_and_has_transcript_reach_the_tree_browse_transcripts_tables_and_search

`test_data_explorer_sort_units.py`

- `test_relevance_sorts_descending_only`: display ordering, not a kept kind; test_data_explorer_sort_db.py::test_every_tree_sort_key_orders_the_whole_folder_across_pages orders name ascending, recorded descending and duration ascending at the route and stable ties are test_paging_a_sorted_list_never_repeats_or_skips
- `test_folders_stay_first_and_ties_break_by_name_then_id`: display ordering, not a kept kind; test_data_explorer_sort_db.py::test_every_tree_sort_key_orders_the_whole_folder_across_pages orders name ascending, recorded descending and duration ascending at the route and stable ties are test_paging_a_sorted_list_never_repeats_or_skips
- `test_missing_values_sort_last_in_either_direction`: display ordering, not a kept kind; test_data_explorer_sort_db.py::test_every_tree_sort_key_orders_the_whole_folder_across_pages orders name ascending, recorded descending and duration ascending at the route and stable ties are test_paging_a_sorted_list_never_repeats_or_skips
- `test_recorded_falls_back_to_created_and_folders_use_their_record_date`: display ordering, not a kept kind; test_data_explorer_sort_db.py::test_every_tree_sort_key_orders_the_whole_folder_across_pages orders name ascending, recorded descending and duration ascending at the route and stable ties are test_paging_a_sorted_list_never_repeats_or_skips
- `test_name_descending_reverses_the_case_folded_order`: display ordering, not a kept kind; test_data_explorer_sort_db.py::test_every_tree_sort_key_orders_the_whole_folder_across_pages orders name ascending, recorded descending and duration ascending at the route and stable ties are test_paging_a_sorted_list_never_repeats_or_skips
- `test_type_size_status_and_facets_compare_their_own_values`: display ordering, not a kept kind; test_data_explorer_sort_db.py::test_every_tree_sort_key_orders_the_whole_folder_across_pages orders name ascending, recorded descending and duration ascending at the route and stable ties are test_paging_a_sorted_list_never_repeats_or_skips
- `test_available_offers_only_what_means_something_here`: display: which sort options the menu offers
- `test_every_route_key_is_a_known_key_with_a_default_direction`: constants consistency of the sort key tables; test_parse_reads_key_and_direction reads a default direction

`test_data_explorer_units.py`

- `test_totals_count_files_and_bytes_per_type_and_flag_unknown_sizes`: display arithmetic of the download estimate; stats by type are asserted at the route in test_data_explorer_filters_db.py
- `test_include_tokens_parse_from_a_query_string_or_a_list`: trivial parser with no rule behind it
- `test_the_signing_cache_never_grows_past_its_bound`: performance: memory bound of a cache
- `test_a_capped_sheet_note_row_is_not_searched`: display detail of table search; test_table_search_matches_every_word_across_all_rows_not_the_preview stays
- `test_preview_transcript_cells_are_cut_and_other_cells_are_not`: display: preview cell truncation
- `test_sheets_are_picked_by_name_ignoring_case`: trivial helper with no branch worth a test
- `test_the_zip_writer_holds_one_file_at_a_time`: performance: peak memory under tracemalloc; readability and collisions stay in test_the_streaming_zip_is_readable_and_names_collisions
- `test_a_deep_tree_is_walked_level_by_level_and_cut_at_the_depth_cap`: variant of the walk cap; test_the_walk_stops_at_the_file_cap_and_says_so keeps the cut-and-say-so rule
- `test_one_walk_loads_a_shared_lookup_once`: performance: lookup count of the per-walk memo
- `test_a_failed_lookup_is_not_remembered`: internal helper (per-walk memo) detail
- `test_a_thumbnail_is_a_small_webp_and_never_the_original`: rendering detail of a derived thumbnail (regenerated on a miss)
- `test_aac_audio_is_copied_and_anything_else_is_encoded`: internal ffmpeg argument detail; the conversion fallback and ceiling tests drive downloads
- `test_an_empty_folder_bundle_says_so`: copy: the note file of an empty bundle
- `test_browse_by_workshop_reaches_tools_and_artisans_through_membership`: asserts equality between where-clause helpers (internal); the tool reached through a linked artisan is test_data_explorer_db.py::test_browse_by_workshop_lists_a_tool_reached_only_through_a_linked_artisan, which data1 keeps for this reason
- `test_a_plain_media_download_falls_back_to_the_original_unless_told_not_to`: mock-only: asserts the arguments a fake was called with
- `test_a_records_media_is_found_by_its_key_or_its_tag`: internal where-clause helper
- `test_browse_labels_match_the_web_rows`: copy: row labels
- `test_the_visibility_check_reads_ids_only`: performance: query shape (group_by on ids, take); visibility itself is test_a_transcript_page_keeps_filling_until_it_is_full_for_a_narrow_viewer
- `test_has_transcript_reads_the_cheap_flag_before_any_text`: performance and internal helper
- `test_a_thumbnail_is_shrunk_before_it_is_turned_upright_or_converted`: performance and rendering detail of a derived thumbnail
- `test_a_thumbnail_waits_a_bounded_time_for_the_render_slot`: performance: render-slot concurrency wait
- `test_file_facts_read_from_extra_metadata_and_only_when_whole`: display: pixel and page facts
- `test_only_unmeasured_images_and_pdfs_are_measured`: internal helper of the display facts; the parser bounds stay as failing-first proofs
- `test_image_size_and_pdf_pages_are_read_from_the_file`: happy path repeated inside test_a_bomb_or_broken_image_is_unknown_and_never_raises and test_a_pdf_claiming_absurd_pages_or_broken_is_unknown_and_never_raises

`test_data_explorer_web_contract.py`

- `test_the_schema_check_catches_a_review_sent_as_a_word`: tests the file's own schema-drift helper, not the server; test_the_overview_the_server_sends_matches_the_shared_schema fails for a review sent as a word

`test_field_voices_units.py`

- `test_the_directory_reads_no_place_finer_than_district_and_no_date_of_birth`: source text: substring checks on an SQL constant plus a removed-function check; a page naming a never-sent key is refused (test_a_page_with_a_never_sent_key_is_refused_before_it_is_signed) and the DB scenarios assert no number, pincode or address reaches an answer
- `test_a_tombstone_written_after_the_batch_was_read_is_never_turned_back_live`: internal helper ledger.planned, exercised through ledger.write_outcomes by test_cross_portal_field_voices.py::test_a_tombstone_written_while_a_batch_was_evaluated_stays_gone

`test_transcript_contract.py`

- `test_the_example_bodies_validate`: framework behaviour: Pydantic validating bodies written in the test, not bodies a client sends (the Checks job 'Every client request body validates against its backend model' checks the Android ones)
- `test_the_english_route_body_and_the_view_fields_are_in_the_contract`: asserts the shared contract file against literals (no server value compared) plus Pydantic on a hand-written body

`test_transcript_export.py`

- `test_a_withheld_recording_has_no_words_in_any_row`: same rule at two layers: test_transcript_export_db.py::test_a_refused_recording_exports_no_words_anywhere loads a refused recording from the consent ledger and checks turns, summary, quotes, glossary and the manifest are empty

`test_transcription_workdir.py`

- `test_only_our_prefixes_are_handed_out`: internal guard of the prefix rule; which files the sweep removes is test_a_sweep_removes_only_our_stale_entries

Cases cut:

- `test_cross_portal_field_voices.py::test_off_is_404_and_a_wrong_bearer_or_nonce_is_401`, 1 to 1: loop variant cut: a short nonce takes the same length check as a missing one; missing bearer, wrong bearer and missing nonce stay on all three routes
- `test_data_explorer_filters_units.py::test_bad_values_answer_422`, 5 to 3: exhaustive variants: one unknown enum value, a malformed date and a reversed range stay; statuses=DONE and portals=elsewhere take the same unknown-value branch as mediaTypes=MOVIE
- `test_data_explorer_sort_units.py::test_parse_reads_key_and_direction`, 5 to 3: exhaustive variants: the default, an explicit direction and a key's default direction stay; blank and upper-case direction went
- `test_data_explorer_sort_units.py::test_parse_refuses_anything_off_the_allow_list`, 6 to 3: exhaustive variants: an unknown key, an unknown direction and an injection-shaped value stay; three more unknown keys went
- `test_field_voices_units.py::test_a_cursor_the_portal_did_not_issue_is_refused`, 5 to 3: exhaustive variants: a forged signature, a missing signature and an over-long cursor stay; a prefixed body and an empty cursor take the signature and length branches again
- `test_field_voices_units.py::test_identity_documents_signatures_and_bank_details_are_the_images_withheld`, 16 to 5: eleven captions here are also cases of the shared identityImage vectors (test_the_legal_floor_image_pattern_holds_the_vectors) with the same verdict; the file-name argument, withheld and kept, and the three over-match guards not in the vectors (riverbank, Rupinder, Opening) stay
- `test_media_transcribe_choice.py::test_the_queue_gate_lets_video_through_and_never_adds_a_job_nobody_asked_for`, 6 to 3: exhaustive variants: a requested video is queued, an unrequested recording is not and a requested image is not; AUDIO requested, VIDEO unrequested and PDF requested repeat those branches
- `test_odia_script.py::test_the_exceptions`, 24 to 3: exhaustive variants over the mapping table: one case per conversion branch stays (a consonant with a combining nukta, a table exception for ya, a zero-width joiner passed through); the plain offset mapping is test_the_production_turn_becomes_odia_script and the no-Devanagari return is test_it_is_idempotent
- `test_odia_store.py::test_other_languages_are_never_touched`, 5 to 2: exhaustive variants: Hindi detected and Marathi with an auto hint stay; the other non-Odia hints repeat the branch, and test_odia_script.py::test_results_convert_only_for_odia loops over them

Helpers removed with their last user:

- `test_consent_ledger.py`: `MIGRATION,BACKEND`: constants and the re/Path imports lost their last user
- `test_data_explorer_sort_units.py`: `_folder,_names`: helpers lost their last user
- `test_data_explorer_units.py`: `tracemalloc`: import lost its last user
- `test_transcript_contract.py`: `VIEW`: constant and the pytest and schema-body imports lost their last user

Kept although slow:

- `test_cross_portal_field_voices.py`: privacy of the peer feed (scrubbing, withdrawal, deletion, neutral copies) on a real database; most of the time is the seeded world and refresh each scenario repeats, owned by the shared _scenario helper
- `test_cross_portal_field_voices.py::test_a_held_ledger_lock_answers_busy`: kept: the 503 Busy reply with Retry-After is contract.DETAIL_BUSY, what the consumer retries on; it costs a second query engine and a 1 s lock wait
- `test_data_explorer_units.py`: 11.86 s DR / 6.31 s FR in the DB shard against 0.28 s in the no-DB job for the same file: the cost is per-test overhead in the DB shard, not the bodies; 24 tests went, the failing-first proofs and the permission, consent, zip-slip, SVG, bomb and export tests stay
- `test_paid_ai_allowance.py`: money: hourly and portal-wide allowances, drafting and measurement spend, three failing-first proofs; 5.34 s in the DB shard against 0.01 s without a database, so the time is shard overhead, not the bodies
- `test_questionnaire_filters_db.py`: one seeded world per test: session and recording lists filter and page to the last row, sort toggle and legacy cursors, sha lookup, whole-session takes with 409/403
- `test_transcript_db.py`: targeted.txt; the pipeline end to end, budget alert and pause once, removed recordings and refused consent ship nothing, English edits need rights
