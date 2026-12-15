# Backend Accounts Specification

## Purpose

This spec covers the rules the backend applies to accounts, workspaces, teams, folders and the metadata of graphs, whichever client calls it. What users see is described in [auth-account-access](../auth-account-access/spec.md), [workspace-team-admin](../workspace-team-admin/spec.md), [workspace-creation](../workspace-creation/spec.md) and [document-library-folders](../document-library-folders/spec.md). How the data is stored is described in [backend-metadata-storage](../backend-metadata-storage/spec.md).

## Requirements

### Requirement: Roles in a workspace

The backend SHALL give each person the highest role that applies:

| Role | Who has it |
| --- | --- |
| Owner | the one user who owns the workspace |
| Admin | a user added as an administrator (called secondary owner in the API) |
| Editor | a user who is an editor of at least one team |
| Member | everyone else with access through a team or a domain |

An administrator SHALL NOT need to be a member of a team. Creating a workspace SHALL NOT make its owner an administrator or a team member. Only the owner SHALL be able to transfer or delete the workspace.

#### Scenario: A person has two roles

- **WHEN** an administrator is also a member of a team
- **THEN** the backend treats them as an administrator

### Requirement: The team Everyone

Creating a workspace SHALL create its primary team `Everyone`. This team marks who belongs to the workspace:

- Adding a person to another team SHALL also add them to `Everyone`, as a member without the right to edit the team. If they are in `Everyone`, their role there SHALL stay the same.
- Removing a person from another team SHALL keep them in `Everyone`.
- Removing a person from `Everyone` SHALL remove them from all teams of the workspace.
- `Everyone` SHALL NOT be renamed or deleted.

#### Scenario: A person is added to one team

- **WHEN** a person is added as an editor of the team Sales
- **THEN** they are an editor of Sales and a member of `Everyone`

#### Scenario: A person is removed from Everyone

- **WHEN** a person is removed from `Everyone`
- **THEN** they're in no team of the workspace

#### Scenario: Someone deletes the primary team

- **WHEN** a client asks to delete `Everyone`
- **THEN** the request fails and nothing changes

### Requirement: Members by domain

A team member entered as `*@domain` SHALL stand for all accounts with an address at this domain, including later ones. It SHALL give the same access to the workspace and to folders as a membership of each person. Domains SHALL be compared without regard to letter case. A domain SHALL NOT be an editor of a team or a viewer of a graph.

#### Scenario: A new account at the domain

- **WHEN** `*@example.org` is in a team and someone then registers with an address at `example.org`
- **THEN** they can open the workspace and the folders of the team

#### Scenario: A domain as an editor

- **WHEN** a client adds `*@example.org` as a team editor
- **THEN** the request fails with 400

### Requirement: Rights to folders

The owner and administrators SHALL have all rights to all folders of their workspace. Other people SHALL have the rights that their teams have together. The rights are reading, adding and removing. A team that has any right to a folder SHALL always be able to read it.

Setting the rights of a team to a folder SHALL replace its previous rights to it at once. A subfolder SHALL be in the same workspace as its parent, and a folder SHALL NOT become a subfolder of itself, directly or indirectly.

#### Scenario: Rights from two teams

- **WHEN** a member is in one team that can read a folder and in another one that can add to it
- **THEN** the member can read the folder and add to it

#### Scenario: A circle of folders

- **WHEN** a client moves a folder into one of its own subfolders
- **THEN** the request fails

### Requirement: Accounts for invited people

When a person without an account is added to a team, as an administrator or as a viewer of a graph, the backend SHALL create an account without a password and with a unique first-login code of 32 random characters. Setting a password SHALL delete the code, so it can be used only once.

With e-mail on, the backend SHALL then send an invitation. With e-mail off, the list of team members SHALL contain the code of a person, but only for the owner and administrators, and only if the person has no access to anything outside of this workspace.

#### Scenario: An invited person sets a password

- **WHEN** a person signs in with the code and sets a password
- **THEN** the code no longer works

#### Scenario: The person also belongs to another workspace

- **WHEN** a person with a pending code has access to two workspaces
- **THEN** neither of their member lists shows the code

### Requirement: Changes are complete or don't happen

A change of accounts, teams, rights or folders that consists of several steps SHALL be stored completely or not at all. An e-mail SHALL be sent only after the change is stored. If one request names the same person twice, the last role SHALL apply.

A list of new team members is checked before the change: the backend SHALL leave out the entries that aren't e-mail addresses and add the others. The response doesn't say which ones were left out.

#### Scenario: Storing fails halfway

- **WHEN** a client adds three members and an error occurs while the second one is stored
- **THEN** none of the three is added and no account is created

#### Scenario: A list with an invalid address

- **WHEN** a client adds a list of three members and one of them isn't an e-mail address
- **THEN** the other two are added, and the request succeeds

### Requirement: Transfer of ownership

Transferring a workspace or a graph SHALL only change its owner. The backend SHALL NOT make the previous owner of a workspace an administrator or a team member, so they lose access unless they have it another way.

#### Scenario: A workspace gets a new owner

- **WHEN** the owner, who is in no team, transfers the workspace
- **THEN** the new owner has all rights, and the previous one has no access

### Requirement: Deleting a workspace

Deleting a workspace SHALL delete its graphs with their content, uploaded files, conversations and index entries, then the files with its settings, its usage counters, and its teams and folders. The accounts of its members SHALL stay. Graphs that are created during the deletion SHALL be deleted too.

If a step fails, the request SHALL fail, and the workspace SHALL stay so that the owner can repeat the deletion.

#### Scenario: Deletion

- **WHEN** the owner deletes a workspace
- **THEN** none of its graphs, documents and items can be found or read
- **AND** its members can still sign in

#### Scenario: A step fails

- **WHEN** the files of one graph can't be deleted
- **THEN** the request fails, and the workspace still exists

### Requirement: Deleting an account

Deleting an account SHALL delete the workspaces and graphs that the person owns, then the account with its memberships and files. The application has no function for it. It is part of the interface for the operator, see [backend-usage-limits](../backend-usage-limits/spec.md).

#### Scenario: A person owns a workspace

- **WHEN** their account is deleted
- **THEN** the workspace is deleted too, for all of its members

### Requirement: Passwords

The backend SHALL store only a salted hash of a password. When a person signs in and their hash was made with older parameters, the backend SHALL replace it with a new one. A password can have at most 256 characters.

#### Scenario: Outdated hash

- **WHEN** the parameters of the hash function were raised and a person signs in
- **THEN** they're signed in, and their password is stored with the new parameters

### Requirement: Pending confirmations

A registration SHALL wait for confirmation for one day and a password reset for one hour. The codes in the e-mails SHALL be random and SHALL work once. They're kept only in memory, so a restart of the backend SHALL make them invalid.

#### Scenario: The link is used twice

- **WHEN** a person opens the confirmation link of a registration again
- **THEN** the second request fails, and the account stays active

### Requirement: Settings of users and workspaces

The settings of a user and of a workspace SHALL be stored as a JSON file each, with the document storage. If there is none, reading SHALL create an empty object. Only the owner and administrators SHALL be able to change the settings of a workspace. A client SHALL be able to send `If-Match` with the version it read, and the backend SHALL refuse the change if the file has changed since.

#### Scenario: Two administrators change the settings

- **WHEN** both read the settings, the first one saves, and the second one saves with the old version in `If-Match`
- **THEN** the second request fails, and the change of the first one stays

### Requirement: Limits

The backend SHALL refuse to exceed these limits:

| What | Limit |
| --- | --- |
| workspaces of one user | 100 |
| administrators of a workspace | 500 |
| teams of a workspace | 500 |
| members of a team | 10,000 |
| folders of a workspace | 1,000 |
| folders of one graph | 50 |
| graphs of one user | 10,000 |
| viewers of a graph | 100 |
| tags of a graph | 7 |
| length of a user name | 30 characters |
| length of other names | 160 characters |
| length of a description | 10,000 characters |

The [usage limits](../backend-usage-limits/spec.md) can be lower.

#### Scenario: One folder too many

- **WHEN** a workspace has 1,000 folders and a client creates another one
- **THEN** the request fails

### Requirement: Search of graphs by name

The backend SHALL keep an OpenSearch index with the names, comments and tags of graphs. A search SHALL return at most 100 graphs, only from those that the user can access, and SHALL rank a match in the name highest.

#### Scenario: Search for a document

- **WHEN** a member searches for a word that is in the names of two graphs, and can access only one of them
- **THEN** the result has only that graph

### Requirement: Functions that aren't supported

The API has parts that this backend doesn't implement: public graphs and links for anonymous access, sharing a folder with another workspace, accounts managed by another account, and knowledge bases outside of workspaces. A request for one of them SHALL fail with an error and SHALL NOT be accepted without an effect.

#### Scenario: A graph is made public

- **WHEN** a client sends `isPrivate=false` for a graph
- **THEN** the request fails, and the graph stays private
