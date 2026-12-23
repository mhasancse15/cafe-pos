# Answers

Every number below is printed and checked by `AnswersTest`, which runs the real engine on the real
seed data:

```
./gradlew :domain:test --tests '*AnswersTest*' --rerun
```

## Q1. Payable of each order and the day's total

| Order | Payable (BDT) |
|---|---|
| O1 | 347 |
| O2 | 876 |
| O3 | 988 |
| O4 | 1,213 |
| O5 | 520 |
| O6 | 970 |
| **Total** | **4,914** |

O4 ends in 13, an amount the simulated terminal declines. The seed orders are past sales, so they are
saved as already paid and are not sent to the terminal.

## Q2. Cash and card totals

- Cash: **2,325** = O1 347 + O3 488 + O5 520 + O6 970
- Card: **2,589** = O2 876 + O3 500 + O4 1,213
- Together 4,914, the same as Q1.

## Q3. Top item

**Croissant, 9 units**: O1 1 + O4 2 + O6 6. The two free ones in O6 count as sold.

## Q4. Working for O3 (16:59, coupon DEVS10)

| Step | Working | BDT |
|---|---|---|
| Iced Tea Large | 120 + 30 = 150; x 3 | 450.00 |
| Chicken Sandwich | 320 x 2 | 640.00 |
| P1 | no bakery items | 0.00 |
| P2 | 16:59 is before 17:00: 10% of 450.00. Exact, no rounding needed | 45.00 |
| Subtotal | 450.00 + 640.00 - 45.00 | 1,045.00 |
| T1 | subtotal is at least 1,000 | 80.00 |
| C1 | 10% of 1,045.00, below the 120 cap. Exact | 104.50 |
| Order discount | C1 is larger than T1 | 104.50 |
| Discounted subtotal | 1,045.00 - 104.50 | 940.50 |
| VAT | 5% of 940.50 = 47.025, half-up to a poisha | 47.03 |
| Exact total | 940.50 + 47.03 | 987.53 |
| **Payable** | half-up to whole BDT | **988** |

Paid as card 500 + cash 488.

## Q5. A card payment of 1,077 BDT

- **Before 0 s:** the app saves a CHARGING payment with a new ref and commits it.
- **0 s:** it calls `charge(107700, ref, callback)` once. The terminal takes the money at once and
  will never call back. The screen shows "Waiting for the card terminal", and other tenders are
  blocked.
- **0 to 15 s:** nothing happens. The app waits and does not call `charge()` again. A rotation
  changes nothing.
- **15 s:** the wait times out and the app calls `queryStatus(ref)`. The answer is APPROVED.
- **Right after:** one transaction sets the payment to APPROVED. If the order is now covered, the
  same transaction assigns the receipt number, sets the order to PENDING, and the screen shows
  "Done". If 1,077 was only a part, the screen shows what is left to pay.

Charges at the terminal afterwards: **one** (`attempts(ref) == 1`). There is no auth code, because
`queryStatus` does not return one. Checked by `PaymentTest`, TC-12.

## Q6. One more Brownie in the TC-06 order

The payable is **1,216**.

| Step | BDT |
|---|---|
| Lines: 820 + 300 + 360 | 1,480.00 |
| P1 | 120.00 |
| P2 | 82.00 |
| Subtotal | 1,278.00 |
| C1: 10% is 127.80, capped | 120.00 |
| Discounted subtotal | 1,158.00 |
| VAT 5% | 57.90 |
| Exact total | 1,215.90 |

P1 did not change because it gives one free unit per *complete* three. The order went from 4 to 5
bakery units, and floor(4 / 3) = floor(5 / 3) = 1. The cheapest unit is still a 120 BDT Brownie. A
sixth bakery unit would give a second free one.
