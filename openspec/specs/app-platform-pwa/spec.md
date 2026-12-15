# Application Platform and PWA Specification

## Purpose

What every page of the frontend relies on: an installable app that tolerates a lost connection, light and dark appearance, a Czech and English interface, a layout for desktop and phone, and updates that reach the user.

## Requirements

### Requirement: Installable as a standalone app

A user SHALL be able to install Twill from a supported browser and launch it from its own icon in its own window.

- **FR-001**: The application MUST be installable to the user's device from a supported browser, so that it can be added to the desktop on a computer or to the home screen on a phone.
- **FR-002**: The installed application MUST launch in a standalone window under the name Twill, with Twill's icon.
- **FR-016**: The application MUST work as a website in browsers that do not support installation.

#### Scenario: Install on desktop

- **GIVEN** Twill is open in a supported browser on a desktop
- **WHEN** the user chooses to add the app to their device
- **THEN** Twill is installed and can be launched from a desktop icon in its own standalone window

#### Scenario: Install on phone home screen

- **GIVEN** Twill is open in a supported browser on a phone
- **WHEN** the user chooses to add the app to the home screen
- **THEN** Twill is installed and launches from a home-screen icon with the app's name and icon

#### Scenario: Unsupported browser

- **WHEN** the app is opened in a browser that does not support installation
- **THEN** the app works as a website

### Requirement: A lost connection does not break the application

When the connection is lost, the application SHALL keep running, say that it is offline, and show what the browser has kept.

- **FR-003**: The browser MUST keep the files of the application, so that it opens offline, and the last successful response to each `GET` request to the API. When such a request cannot reach the server, the kept response MUST be used. While the server can be reached, its response MUST be used.
- **FR-003a**: The browser MUST NOT keep responses to other requests, responses marked `no-store`, or responses to account activation, invitation, and sign-out requests. It MUST remove first-login codes from team member lists it keeps. Signing out MUST delete all kept API responses.
- **FR-004**: Pages that are open when the connection is lost MUST stay usable for what they have already loaded.
- **FR-005**: A page whose data was not kept MUST show its error message instead of a blank screen. This includes the items on the dashboard and related items, which are requested with `POST`.
- **FR-006**: While the device is offline, the application MUST show a banner that says so and that previously loaded content may still be available. When the workspace configuration comes from a kept response, the application MUST also say when it was loaded.
- **FR-007**: When the connection is back, the application MUST remove the banner and use live data for the next requests, without a restart.

#### Scenario: Connection is lost while a page is open

- **GIVEN** the user has a page with loaded content open
- **WHEN** the device goes offline
- **THEN** the content stays visible and the banner says that the user is offline

#### Scenario: Kept response is used

- **GIVEN** the user loaded data through a `GET` request while online
- **WHEN** they open the same data while offline
- **THEN** the last kept response is shown

#### Scenario: Content was not kept

- **GIVEN** the user is offline
- **WHEN** they open content whose response was not kept
- **THEN** the page shows its error message, with the offline banner above it

#### Scenario: Connection returns

- **WHEN** the connection is restored
- **THEN** the banner disappears and the next requests go to the server

#### Scenario: Sign-out on a shared device

- **WHEN** the user signs out
- **THEN** the API responses kept in the browser are deleted

### Requirement: Theme and language follow the user's choice

The app SHALL start in light mode, SHALL let the user switch between light and dark mode and between Czech and English, and SHALL keep the choice. [user-settings](../user-settings/spec.md) describes how the choice is saved to the user's account.

- **FR-008**: The application MUST support a light appearance mode and a dark appearance mode.
- **FR-009**: The application MUST use light mode as the default appearance when the user has not chosen a mode.
- **FR-010**: Users MUST be able to switch the interface between light and dark mode, and the whole interface MUST reflect the chosen mode.
- **FR-011**: The application MUST present its interface in Czech and in English. Until the user chooses, it MUST use Czech if Czech is among the browser's languages, and English otherwise.
- **FR-012**: Users MUST be able to switch the interface language between Czech and English, and all interface text MUST be presented in the selected language.
- **FR-013**: The chosen appearance and language MUST stay in effect on later visits.

#### Scenario: Light mode by default

- **GIVEN** a user opens the app for the first time
- **WHEN** the app loads
- **THEN** the interface is presented in light mode by default

#### Scenario: Switch to dark mode

- **GIVEN** the app is in light mode
- **WHEN** the user switches to dark mode
- **THEN** the whole interface is shown in dark mode

#### Scenario: Switch interface language

- **GIVEN** the interface is in one language
- **WHEN** the user selects the other of Czech or English
- **THEN** all interface text is presented in the selected language

#### Scenario: Theme and language persist

- **GIVEN** the user has chosen a theme and language
- **WHEN** they close and reopen the app
- **THEN** their chosen theme and language are still in effect

#### Scenario: No stored preference

- **WHEN** no theme or language has been chosen, or the choice cannot be read
- **THEN** the app uses light mode, and Czech or English according to the browser's languages

### Requirement: Responsive layout on desktop and phone

The layout SHALL fit the screen: the full experience on a desktop, the primary target, and a readable, tappable layout on a phone.

- **FR-014**: The application layout MUST be responsive, providing the full experience on desktop (the primary target) and remaining usable on mobile-width screens.
- **FR-015**: On mobile-width screens, the application MUST adapt its layout so that content is readable and controls are reachable without horizontal scrolling or clipped elements.

#### Scenario: Desktop-width layout

- **GIVEN** the app is open on a desktop-width screen
- **WHEN** the user views any primary screen
- **THEN** the layout uses the available width efficiently and presents the full desktop experience

#### Scenario: Phone-width layout

- **GIVEN** the app is open on a phone-width screen
- **WHEN** the user views the same screen
- **THEN** the layout adapts so text is readable and controls are reachable without horizontal scrolling or clipped elements

#### Scenario: Resizing the window

- **WHEN** the window is resized between large and small widths
- **THEN** the layout adapts, without horizontal scrolling or clipped controls

### Requirement: Updated app versions reach the user

- **FR-017**: When a newer version of the application is available, the application MUST load it the next time the user moves to another page or reloads, without any action by the user.

#### Scenario: Updated app version

- **GIVEN** the installation was updated while the user has the app open
- **WHEN** the app has noticed the new version and the user opens another page
- **THEN** the page is loaded from the server in the new version
