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
