# Decisions and checkpoints

## C1. Why not Double, and how 47.025 is rounded

A `Double` stores binary fractions, and most decimal amounts have no exact binary form. 1,094.31 is
really stored as a value very slightly off 1,094.31. One value looks fine, but the error matters in
two places: when many values are added, and when a value sits exactly on a rounding boundary. 47.025
is on such a boundary: if the stored value is a hair below it, half-up gives 47.02 instead of 47.03.
Comparing money with `==` ("is the order fully paid?") is also unsafe. A `Long` of poisha is exact.

By hand, for a discounted subtotal of 940.50 BDT:

1. 940.50 BDT = 94,050 poisha.
2. 5% is 94,050 x 500 / 10,000 = 4,702.5 poisha, which is 47.025 BDT.
3. Half-up: add half of the divisor before the integer division:
   (94,050 x 500 + 5,000) / 10,000 = 47,030,000 / 10,000 = 4,703 poisha.
4. VAT = 47.03 BDT.

## C2. What the card wrapper does with each callback

`CardGateway.charge()` waits on a `CompletableDeferred` for at most 15 seconds.

- **(a) Once:** the callback completes the deferred. We return Approved or Declined.
- **(b) Twice:** the second `complete()` returns false and does nothing. Even if a second result got
  through, `settleCard` only changes a payment that is still CHARGING or UNKNOWN, so there is one
  payment and one order.
- **(c) Never:** after 15 s we call `queryStatus(ref)`, which never charges. APPROVED and DECLINED
  are final. Anything else is Unknown, and Unknown is never charged again.
- **(d) After cancellation:** nobody is waiting, so the callback is ignored safely. The payment row
  still says CHARGING, so the next start asks `queryStatus(ref)`. Rotation does not cancel the
  charge at all, because it runs in an application scope and not in the ViewModel.

## D1. Server time

Each server response carries `serverTime`. I save an anchor: (server time, `elapsedRealtime`, boot
count). Server time now = anchor + time elapsed since then. `elapsedRealtime` keeps counting while
the app is closed and ignores changes to the phone's clock, so this works offline and after an app
restart.

A reboot resets `elapsedRealtime`; the boot count tells us that happened. Offline after a reboot
there is no exact answer, so the app continues from the last server time it saw plus the time since
boot, shows "Time not verified", and marks those orders `timeVerified = false`. I chose this over
blocking sales. The cost: this clock can run behind by however long the phone was off, so an order
could get the previous day or an expired coupon. The next response corrects the clock.

## D2. Order states

| State | Meaning | What the cashier sees | Next |
|---|---|---|---|
| OPEN | Prices frozen, not fully paid | Payment screen with the amount left | PENDING, CANCELLED |
| PENDING | Paid and saved, not on the server | "Waiting to sync" | SYNCED, FAILED |
| SYNCED | Server has it | "Synced" and the server number | final |
| FAILED | 5 uploads failed | "Upload failed" with a Retry button | PENDING (attempts back to 0) |
| CANCELLED | Abandoned with no money taken | Not listed as a sale; row is kept | final |

There is no SYNCING state on purpose: a killed app would leave an order stuck in it. A failed order
stops blocking the ones behind it. An order with an approved or unknown card payment cannot be
cancelled, because the terminal SDK has no refund.

Card payments have their own states: CHARGING, then APPROVED, DECLINED or UNKNOWN. UNKNOWN blocks
other tenders until it is settled by "Check again" or by the cashier reading the terminal slip.

## D3. When the ids are created and stored

1. Tap "Pay": the client order id is created and the order and its lines are saved as OPEN.
2. Tap "Charge": a new card ref is created and saved as a CHARGING payment, in a transaction that
   also checks there is no other unresolved card payment.
3. Only after that commit do we call `charge(ref)`.
4. The result is saved. If the order is now covered, the same transaction approves the payment,
   assigns the receipt number and moves the order to PENDING.

So money can never move for a ref the database does not know. `charge()` is called in one place,
for a row that was just inserted; recovery only calls `queryStatus`. A retry after a decline is a
new payment with a new ref.

If the app dies between 2 and 3, the ref was never charged and the terminal says NOT_FOUND. We
cannot tell that apart from a terminal that lost its memory (the simulated one does, because it
lives in our process), so the payment becomes UNKNOWN and the cashier decides from the slip.

## D4. Split payments

Card first, cash last. Card is the tender that can fail, and cash is the one that is awkward to hand
back. A cash payment must cover everything that is left, so it always completes the order. That
means "cash taken, then card declined" cannot be recorded in the app. If the cashier has physically
taken notes too early and the card is declined, nothing about the cash is saved: they either enter
it as cash for the whole remaining amount, or try another card, or give it back.

An approved card part is kept if a later card is declined; only the rest is still to be paid.

## D5. Catalog changes while orders are unsynced

The old prices are sent and printed: the customer has already paid them. Names, unit prices,
discounts and totals are copied into the order when it is opened, with the catalog version, and the
upload is built from those rows only. An OPEN order also keeps its prices. A cart that is not yet
an order is repriced with the new catalog, and an item that is no longer valid must be removed.

## D6. Room schema and JSON

- `orders`: `seq` (auto-increment, gives the sync order), unique `clientOrderId`, unique `receiptNo`,
  status, business day, times, frozen totals, discounts (JSON), catalog version, sync attempts.
- `order_lines`: a copy of product name, category, size, options (JSON), quantity and prices.
- `payments`: primary key `ref`, type, state, amount, tendered, change, auth code.
- `receipt_counters`: last number used per business day.
- `catalog` and `cart`: one JSON row each.

Values the summary adds up or filters on are real columns. Discounts and options are only displayed
and sent, so JSON is simpler than two more tables. `payments.ref` as a primary key makes the database
reject a second payment with the same ref.

The upload is one JSON object: ids, receipt number, business day, times, catalog version, lines,
discounts, totals and payments. All money is integer poisha. See `OrderDto`.

Smaller choices: the business day and receipt number use the time the order was **paid**; prices use
the time it was **opened**. Hazelnut on an Iced Tea is blocked, because R1 needs a milk that Iced Tea
does not offer.

## C3. The POST arrives, then the app is killed before the response

1. The server has the order. Our row still says PENDING, because we only write SYNCED after reading
   a response.
2. On the next launch the app schedules the sync work. (WorkManager may also restart it by itself.)
3. The worker takes the oldest PENDING order and posts the same rows with the same client id.
4. The server finds that id, creates nothing, and returns the original number with
   `duplicate = true`.
5. We treat that as success: save the server number and set SYNCED. One order on each side.

## C4. The phone says 19 November and the app is offline

The sale belongs to the server's day, for example 20 November. The app never reads the phone's
clock. It takes the last saved server time, adds `elapsedRealtime` since then, and converts the
result to a date in Asia/Dhaka. Changing the phone's date affects none of those three.
The one weak case is offline after a reboot, described in D1.
