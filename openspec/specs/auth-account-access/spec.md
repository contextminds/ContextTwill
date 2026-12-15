# Authentication and Account Access Specification

## Purpose

How people get into Twill: sign in with email and password, register an account, accept an invitation, and recover a forgotten password.

## Requirements

### Requirement: Sign in with email and password

A person who is not signed in SHALL be shown the sign-in page and, with valid credentials, be taken to the home page of their most recent workspace. If they cannot get in, the page SHALL show the reason and a way to get help.

- **FR-001**: When a user is not currently authenticated, the system MUST present the sign-in page before granting access to any protected part of the application.
- **FR-001a**: When a user already has a valid, unexpired session, the system MUST NOT show the sign-in page and MUST take the user directly to the application home page.
- **FR-002**: The system MUST allow a user to sign in with an email address and password.
- **FR-004**: On successful sign-in, the system MUST establish an authenticated session for the user and redirect them to the application home page.
- **FR-004a**: An email/password sign-in request MUST ask the backend for the longest session it allows, 43,200 minutes (30 days).
- **FR-005**: On failed sign-in — including invalid credentials or a non-existent user — the system MUST display an appropriate error message and keep the user on the sign-in page.
- **FR-006**: The sign-in page MUST show the registration link only when the validated runtime configuration sets `protectedOperations.signUp` to `false`, and the password recovery link only when it sets `backendEmailEnabled` to `true`. [frontend-runtime-configuration](../frontend-runtime-configuration/spec.md) says how the flags are loaded and when saved flags are used.
- **FR-007**: The sign-in page MUST display a clearly visible support contact for users who cannot sign in. The contact is set when the frontend is built (`PUBLIC_SUPPORT_CONTACT`).

#### Scenario: Unauthenticated visitor sees the sign-in page

- **GIVEN** an unauthenticated visitor with a valid account
- **WHEN** they open the application
- **THEN** the sign-in page is displayed

#### Scenario: Valid session skips sign-in

- **GIVEN** a visitor who already has a valid, unexpired session
- **WHEN** they open the application
- **THEN** the sign-in page is skipped and they are taken directly to their home page

#### Scenario: Successful sign-in

- **GIVEN** the sign-in page
- **WHEN** the user enters correct email and password
- **THEN** they are signed in and redirected to their home page

#### Scenario: Sign-in requests the maximum session lifetime

- **GIVEN** the sign-in page
- **WHEN** the user submits their email and password
- **THEN** the frontend requests an authenticated-session lifetime of 43,200 minutes (30 days)

#### Scenario: Failed sign-in

- **GIVEN** the sign-in page
- **WHEN** the user enters an email or password that does not match any account
- **THEN** an appropriate error message is shown and the user remains on the sign-in page

#### Scenario: Case-insensitive email

- **GIVEN** the user enters an email that differs only in letter case from their registered email
- **WHEN** they submit correct credentials
- **THEN** they are signed in (the email is treated case-insensitively)

#### Scenario: Support contact is available

- **GIVEN** the sign-in page
- **WHEN** the user cannot sign in
- **THEN** a clearly visible support contact is available on the page

#### Scenario: Links to registration and recovery

- **GIVEN** the sign-in page and a validated runtime configuration with sign-up protection disabled and `backendEmailEnabled` set to `true`
- **WHEN** the user needs to register or has forgotten their password
- **THEN** links to registration and to password recovery are available on the page

#### Scenario: Backend email is disabled on sign-in

- **WHEN** the sign-in page receives a valid runtime configuration with sign-up protection disabled and `backendEmailEnabled` set to `false`
- **THEN** the registration link and credential sign-in are available
- **AND** the forgotten-password recovery link is absent

#### Scenario: Sign-up is protected

- **GIVEN** a validated runtime configuration with `protectedOperations.signUp` set to `true`
- **WHEN** a signed-out user opens sign-in
- **THEN** the registration link is absent and credential sign-in remains available
- **AND** opening `/register` directly displays the protected registration form

#### Scenario: Unknown email on sign-in

- **WHEN** the user attempts to sign in with an email that has no account
- **THEN** the same clear "invalid credentials" outcome is produced as for a wrong password, and the user stays on the sign-in page

### Requirement: Sign in with an invitation code

Twill SHALL provide a public `/sign-in-with-invitation-code` route that requires nonempty `email` and `code` query parameters. For a signed-out visitor with both parameters, Twill SHALL verify the pair with `GET /api/login-with-invitation-code` before displaying the password form. The form SHALL show the invited email as read-only and require a first password that satisfies the registration password policy and an identical confirmation. On submission Twill SHALL send a form-encoded `POST /api/login-with-invitation-code` containing only `email`, `code`, and `newPassword`, so the backend uses its default session lifetime. Invitation sign-in SHALL be available regardless of the runtime settings for public sign-up and automatic email.

#### Scenario: Invitation link is incomplete

- **WHEN** a visitor opens the route with either required parameter missing or empty
- **THEN** Twill shows an incomplete-link message and offers a link to regular sign-in
- **AND** Twill neither calls the invitation API nor displays the first-password form

#### Scenario: A valid invitation is redeemed

- **GIVEN** a signed-out visitor opens a link whose email and code are accepted by the validation endpoint
- **WHEN** the visitor submits a password that meets the rules and an identical confirmation
- **THEN** Twill submits the first password once while the request is pending
- **AND** after a successful response Twill establishes the session from the returned token and replaces the invitation URL with the signed-in application entry point

#### Scenario: Password confirmation does not match

- **GIVEN** the backend has accepted the invitation link
- **WHEN** the password fails the password rules or the confirmation differs
- **THEN** Twill displays the relevant guidance and leaves the form unavailable for submission

#### Scenario: Backend rejects the invitation

- **WHEN** validation rejects the supplied pair as malformed or unavailable, or submission returns `404` because the code is invalid or has already been consumed
- **THEN** Twill shows that the invitation code is invalid or has already been used and offers a link to regular sign-in

#### Scenario: Invitation service is temporarily unavailable

- **WHEN** a network failure, timeout, or server failure prevents validation or submission
- **THEN** Twill reports that the operation could not be completed and makes a retry available for the failed step

#### Scenario: The invited account is already signed in

- **GIVEN** a visitor has a valid session for the email in the invitation link, compared case-insensitively
- **WHEN** the visitor opens the invitation
- **THEN** Twill displays that the invitation code has already been used and leaves the session in place

#### Scenario: A different account is signed in

- **GIVEN** a visitor has a valid session for a different email
- **WHEN** the visitor opens the invitation
- **THEN** Twill keeps the active session and explains that the visitor can open the link in a private window or sign out first, and offers to continue to the application
- **AND** Twill does not display the first-password form or submit the invitation

### Requirement: Register a new account with email verification

A new user SHALL be able to register by entering an email address and creating a password, and optionally a display name visible to other users. The frontend MUST submit its active locale, `cs` or `en`, with each registration request, including a request to send the verification email again. The backend MUST generate the content of the verification email; the frontend MUST NOT submit an email subject, body, link, or template.

When `backendEmailEnabled` is `true`, the user is shown a "check your email" screen and must open the link from that email, on any device or browser, to create the account. Opening the link also signs them in there. When `backendEmailEnabled` is `false`, the backend creates the account right away and the frontend redirects to sign-in.

- **FR-008**: The system MUST allow a user to register by entering an email address and creating a password.
- **FR-009**: The system MUST allow a user to optionally provide a display name during email/password registration, which will be visible to other users.
- **FR-010**: Each registration request, including a resend request, MUST contain the frontend locale active when the request is sent, `cs` or `en`.
- **FR-011**: When backend email is enabled, the backend MUST generate and send the verification link email without accepting client-supplied email content. The system MUST NOT present any field for manually entering a verification code.
- **FR-012**: When backend email is enabled, the system MUST create the account only once the verification link has been opened, and MUST then immediately establish an authenticated session for the user in the browser where the link was opened. When backend email is disabled, successful registration MUST create the account and the frontend MUST redirect to `/sign-in` without showing the check-email screen.
- **FR-013**: A verification link MUST be valid for 24 hours and for one use. The system MUST reject an invalid, expired, or used link, say so, and offer a link to registration. Pending registrations are kept in the backend's memory, so restarting the backend invalidates links that have not been opened.
- **FR-014**: The system MUST NOT create a second account for an email address that already has one. When backend email is disabled, the registration itself is rejected. When it is enabled, the address is checked only when the verification link is opened.
- **FR-015**: The system MUST treat the email address as the primary user identifier and MUST compare it case-insensitively for sign-in, duplicate detection, and recovery.
- **FR-016**: A password MUST have 12 to 256 characters and include at least one uppercase letter, one lowercase letter, and one number. During registration the user MUST repeat the password, and the two entries MUST match before the form can be submitted.

#### Scenario: Successful registration submission

- **GIVEN** backend email is enabled and the registration page is using either the Czech or English locale
- **WHEN** the user enters a new email, a compliant password repeated identically, and optionally a display name
- **THEN** the frontend submits the email, password, optional display name, and active `cs` or `en` locale without client-supplied email content
- **AND** a backend-generated verification link is emailed to that address
- **AND** the user is shown a "check your email" screen with no field for entering a code

#### Scenario: Successful registration submission with backend email disabled

- **GIVEN** a validated runtime configuration with `backendEmailEnabled` set to `false`
- **WHEN** the backend accepts the registration
- **THEN** the frontend redirects to `/sign-in` without showing the check-email or resend screen

#### Scenario: Registration uses the persisted language choice

- **GIVEN** the user has previously selected and persisted Czech or English
- **WHEN** the user submits registration
- **THEN** the registration request contains that selected locale

#### Scenario: Registration uses browser language on first use

- **GIVEN** the user has no persisted language choice
- **WHEN** the frontend initializes and the user submits registration
- **THEN** the registration request contains `cs` when a Czech browser language is available and `en` otherwise

#### Scenario: Opening the verification link activates the account

- **GIVEN** a pending registration
- **WHEN** the user opens the verification link from their email before it expires
- **THEN** the account is created and the user is immediately signed in, in whichever browser opened the link, and redirected to their home page

#### Scenario: Duplicate email rejected

- **GIVEN** backend email is disabled
- **WHEN** the user registers with an email that already belongs to an account
- **THEN** the registration is rejected with a message that the email is already in use, and no second account is created

#### Scenario: Verification link for an address that already has an account

- **GIVEN** backend email is enabled and the address already has an account
- **WHEN** the user opens the verification link
- **THEN** the page says that the link is invalid, expired, or already used, and no second account is created

#### Scenario: Verification cannot be completed

- **WHEN** the server cannot be reached while a verification link is being opened
- **THEN** the page says so and offers to try again
- **AND** a link without a code is reported as unusable without calling the server

#### Scenario: Password strength enforced

- **GIVEN** the registration password fields
- **WHEN** the password is shorter than 12 or longer than 256 characters, or lacks an uppercase letter, a lowercase letter, or a number
- **THEN** the form indicates the requirement is not met and does not proceed

#### Scenario: Repeated password must match

- **GIVEN** the registration password fields
- **WHEN** the repeated password does not match the first
- **THEN** the form indicates the mismatch and does not proceed

#### Scenario: Resending the verification email

- **GIVEN** the "check your email" screen after registration
- **WHEN** the user requests that the email is sent again
- **THEN** the frontend repeats the registration request with the locale active at resend time and without client-supplied email content
- **AND** the backend generates and sends another verification email

#### Scenario: The check-your-email screen is reloaded

- **WHEN** the user reloads the "check your email" screen, so the entered registration is gone
- **THEN** the screen offers to start again instead of sending the email again

### Requirement: Recover a forgotten password

When backend email is enabled, a user who cannot remember their password SHALL be able to enter their email address, after which they are shown a "check your email" screen. The frontend MUST submit only the email address; the backend MUST generate the content of the email. The link in the email, opened on any device or browser, leads to a page where the user sets a new password. Saving it signs them in. There is no code to type in anywhere.

- **FR-017**: When backend email is enabled, the system MUST allow a user who has forgotten their password to request recovery by entering their email address, after which a backend-generated password-reset link (not a manually typed code) is sent to that email without accepting client-supplied email content.
- **FR-018**: The system MUST allow the user to set a new password on the page that a valid password-reset link leads to, under the same password rule as registration (FR-016). No field for entering a reset code is presented.
- **FR-019**: A password-reset link MUST be valid for 1 hour and for one use. With a valid link and a password that meets the rule, the system MUST change the password, sign the user in, and open the application. Otherwise it MUST reject the change with a clear message and leave the password unchanged. Restarting the backend invalidates links that have not been used.

#### Scenario: Requesting password recovery

- **GIVEN** backend email is enabled and the user is on the password recovery page
- **WHEN** the user submits the email of an existing account
- **THEN** the frontend submits only the email address and no client-supplied email content
- **AND** a backend-generated password-reset link is emailed to that address
- **AND** the user is shown a "check your email" screen with no field for entering a code

#### Scenario: The recovery email cannot be requested

- **WHEN** the backend rejects the request
- **THEN** the page says that the email could not be sent and asks the user to check the address

#### Scenario: Resending the password-reset email

- **GIVEN** the password-recovery "check your email" screen
- **WHEN** the user requests another password-reset email
- **THEN** the frontend submits only the email address and no client-supplied email content
- **AND** the backend generates and sends another password-reset email

#### Scenario: Resetting the password via the link

- **GIVEN** a password-reset link
- **WHEN** the user opens it before it expires and enters a new compliant password on the page it leads to
- **THEN** the frontend submits the link's code and the new password
- **AND** the password is changed and the user is signed in and taken to the application

#### Scenario: Weak new password rejected

- **GIVEN** the reset-password page reached via the link
- **WHEN** the new password does not meet the strength requirement
- **THEN** the form explains the requirement and cannot be submitted

#### Scenario: Invalid, expired, or reused link

- **GIVEN** a password-reset link
- **WHEN** it is invalid, expired, or already used and the user submits a new password
- **THEN** the page says that the link is invalid, expired, or already used and offers to request a new one, and the password is unchanged
- **AND** a link without a code is reported as unusable as soon as it is opened

### Requirement: Session expiry never fails silently

- **FR-020**: When a user's session expires, the next request that needs it MUST take the user to the sign-in page, which says that the session expired. After signing in again, the user MUST be returned to the address where they were.
- **FR-020a**: For authenticated frontend requests, only an HTTP `401 Unauthorized` response MUST invalidate the local session and start sign-in again. An HTTP `403 Forbidden` response MUST be treated as an authorization failure and MUST NOT clear a valid session or redirect the user to sign-in.

#### Scenario: Session expires while the user is working

- **GIVEN** the user's session expires while they are working
- **WHEN** the application sends the next authenticated request and receives HTTP `401`
- **THEN** the user is taken to the sign-in page with a message that the session expired
- **AND** after signing in they return to the same address

#### Scenario: Forbidden response preserves the session

- **GIVEN** a signed-in user
- **WHEN** an authenticated frontend request receives an HTTP `403 Forbidden` response
- **THEN** the authorization failure is surfaced without clearing the session or redirecting the user to sign-in

### Requirement: Require a master key for protected email registration

The email registration flow SHALL require a masked, nonblank Master key field when `protectedOperations.signUp` is true. It SHALL send the entered value unchanged as the `masterKey` form field in `POST /api/register`. When the flag is false, the flow SHALL hide the input and omit the field.

#### Scenario: An initial protected registration needs a key

- **GIVEN** sign-up protection is enabled
- **WHEN** the user completes the registration form but leaves Master key blank
- **THEN** the frontend identifies the missing input and sends no registration request

#### Scenario: The backend rejects a protected registration

- **WHEN** `POST /api/register` rejects a protected registration with HTTP `403`
- **THEN** the frontend displays a localized message that registration was denied and lets the user correct the key and retry
- **AND** the submitted key does not appear in the error message

#### Scenario: Protection is disabled

- **WHEN** a user submits registration with sign-up protection disabled
- **THEN** the registration request includes the active locale and omits `masterKey`

### Requirement: Ask for a key when resending a protected verification email

The verification email resend flow SHALL apply the same sign-up flag. A protected resend SHALL ask the user to enter the key again and SHALL submit it with the locale active at resend time. The frontend SHALL keep entered keys only in transient form state and SHALL clear them on success or when the form is left.

#### Scenario: The user requests a protected resend

- **GIVEN** the user is on the check-email screen after protected registration
- **WHEN** the user requests a replacement verification email
- **THEN** the resend requires a new masked key entry before sending `POST /api/register`
- **AND** the key is cleared after the request succeeds

#### Scenario: The user activates their account

- **WHEN** the user opens a verification link
- **THEN** the activation flow does not prompt for a master key
