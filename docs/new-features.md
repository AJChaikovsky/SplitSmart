# New features in Project 2.5

Feature summaries for the group document. AI-assisted: the code, its tests and this summary were
written with Claude. Review them before submitting.

| # | Feature | Source |
|---|---|---|
| 1 | In-app reminders | Instructor's list |
| 2 | Receipt management | Instructor's list |
| 3 | Split from receipt (AI) | Our own addition |

All three keep the app's layers: model → repository → business manager → screen. Nothing from the
earlier features was removed.

## 1. In-app reminders

**What it does.** A member who is owed money can remind the person who owes it.

**How to use it**
1. Open a group's **Balances** tab. Rows where someone owes you have a **Remind** button.
2. Confirm. The app fills in the amount they owe right now.
3. The recipient opens **Reminders** on the Home screen (a badge shows how many are unread) and uses
   **Mark as read** / **Mark as unread**.

**Requirements**

| Requirement | How it is met |
|---|---|
| Send to group members who owe you | Remind button, shown only on debts owed to you |
| View received reminders | Reminders tab, newest first |
| Show sender, amount and group | On every reminder, with the date and time |
| Mark read or unread | Button on every reminder |
| Stored persistently | Firestore collection `reminders` |

**Rules**
- Both people must be in the group, and the recipient must owe the sender when it is sent.
- The amount is a record of what was owed then. It doesn't change after a payment.
- Only the recipient can change read/unread. Reminders can't be edited or deleted, and there is no
  limit on sending them.

**Main code:** `Reminder`, `IncomingReminder`, `ReminderRepository`, `ReminderManager`,
`ReminderAdapter`; changes in `GroupBalanceFragment` and `HomeActivity`.

**Design notes.** Firestore security rules can't add up balances, so the rules check membership and
identity while `ReminderManager` checks the debt.

## 2. Receipt management

**What it does.** Receipt photos can be attached to an expense and viewed by the whole group.

**How to use it**
1. On the add or edit expense form, tap **Add receipt** and pick a photo (up to 3).
2. Tap a thumbnail on the form to remove it, then **Save**.
3. On the expense screen, tap a thumbnail to enlarge it. The expense creator can also delete it there.

**Requirements**

| Requirement | How it is met |
|---|---|
| Attach when creating or editing | Add receipt on both forms, using Android's photo picker |
| View and delete | Thumbnails, full-size viewer, delete with confirmation |
| Group members can view | Any current member; people outside the group cannot |
| Stored in the database, linked to the expense | Firestore `expenses/{expenseId}/receipts/{1..3}` |

**Rules**
- Only the expense creator adds or deletes receipts (the same person who can edit the expense).
- Images are shrunk to at most 600 KB, turned upright, and stored as JPEG in Base64.
- Deleting an expense or a group deletes its receipts.
- If a photo fails to upload after the expense is saved, saving again doesn't create a second expense.

**Main code:** `Receipt`, `ReceiptRepository`, `ReceiptManager`, `ReceiptImages`,
`ReceiptViewerActivity`; changes in `CreateExpenseActivity`, `ExpenseDetailActivity`,
`ExpenseRepository`.

**Design notes.** Images are in Firestore because Firebase Storage requires a paid plan. They are in
a subcollection so lists of expenses never download images. Three fixed ids let the security rules
enforce the limit.

## 3. Split from receipt (AI)

**What it does.** Reads a receipt photo, works out who had what from a typed sentence, and fills in
an Exact split.

**How to use it**
1. Add a receipt on the expense form and tap **Split from receipt**, then **Read receipt**.
2. Type who had what, such as "Everyone shared the pizza, I had the salad", and tap **Match items**.
3. Tap any item to fix its name, price or people. Tax, tip, fees, discount and total can be edited.
4. Tap **Use this split**, review the form, and save.

**Rules**
- Nothing is sent until a button is tapped, and the screen says what is sent to Anthropic.
- The AI only reads and matches. The app does the math in whole cents: shared items split evenly (or
  by the number each person had), and tax, tip, fees and discounts follow what each person ordered.
- It can't be used until every priced item has someone and the lines equal the receipt total exactly.
- The existing manual splits still work if the AI service is unavailable.
- Each person gets 20 reads and 60 matches a day.

**How it works.** App → Cloudflare Worker (`worker/`) → Claude Sonnet 5.5. The Worker keeps the API
key out of the app, verifies the Firebase login, reads the group with the user's own token so
Firestore rules decide membership, and applies the daily limits. Claude receives the photo, item
names, member names and the description, not user ids, emails or login tokens. The Worker doesn't
store photos or descriptions.

**Main code:** `ReceiptBill`, `ReceiptItem`, `ReceiptReader`, `ReceiptSplitManager`, `ReceiptJson`,
`ReceiptApiClient`, `ReceiptSplitActivity`; `worker/src`.

**Limits.** It needs internet access and a running Worker, and each use costs a small amount
(estimated 1–4 cents per receipt). Results can be wrong, which is why the user reviews them.

## Smaller changes
- Amounts owed to you are green and amounts you owe are red on friend and balance rows.
- `SplitPreviewTest` was missing an import, which stopped all Espresso tests from compiling.

## Security rules
`firestore.rules` gained rules for reminders and receipts and was published to `splitsmart-team10` on
2026-11-30. That also published the Nov 6 settlement rules for the first time: the payer or the
recipient may record a settlement, and its creator may change only the amount and note.

## Tests

| Tests | Cases | Result on 2026-11-30 |
|---|---|---|
| Reminders, JUnit (`RemindersTest`) | WB-35 to WB-39 | 5 pass |
| Receipts, JUnit (`ReceiptsTest`) | WB-40 to WB-45 | 6 pass |
| Split from receipt, JUnit (`ReceiptSplitTest`, `ReceiptJsonTest`) | WB-46 to WB-54 | 9 pass |
| All JUnit tests in the project | | 103 pass |
| Receipt form, Espresso (`ReceiptFormTest`) | BB-32 to BB-34 | 3 pass |
| Reminders tab, Espresso (`RemindersTabTest`) | BB-35, BB-36 | BB-35 passes; BB-36 skipped (needs a received reminder) |
| Split from receipt, Espresso (`ReceiptSplitTest`) | BB-37 to BB-39 | 3 pass |
| Worker (`worker/test`) | | 14 pass |
| Security rules, local Firestore emulator (not in the repo) | | 56 pass |

**Checked by hand on the live system**
- Receipts: saved an expense with one, viewed it, deleted it, added it again by editing, then deleted
  the expense. Balances returned to their starting values.
- Split from receipt: one computer-made receipt was read, matched and split correctly. A first
  attempt matched nothing; the Worker now asks for item ids and reports an unusable answer.

**Not yet checked**
- Sending a reminder between two live accounts, and "I was paid" settlements under the new rules.
- Split from receipt with real photographs (crumpled, faded, handwritten tip), saving such a split
  live, and the Worker's processing time against Cloudflare's free 10 ms limit.
- The full Espresso suite together, because some tests write to the live database.

## Running it
- Unit tests: `./gradlew testDebugUnitTest` (JDK 21).
- Espresso: see the main README. Worker: see `worker/README.md`.
- Group mates don't need an API key; the app uses the deployed Worker.
