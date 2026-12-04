# Findings: why each problem happened

[DIAGNOSIS.md](DIAGNOSIS.md) is what I saw before touching the code. This file is what I found when I went looking for the causes. Line numbers refer to `BatchTally.java` as it was handed over (the first commit).

Most of these come down to one thing: the original code had every worker thread writing into the same map, list and number at the same time. Java's plain `HashMap`, `ArrayList` and `long` are not built for that. Marking the fields `final` (line 18 says they're "safe to share... right?") doesn't help. `final` only stops the field from being pointed at a different map. It does nothing to stop several threads changing what's inside it.

## 1. Log readers were never closed

**What happened.** Every file was opened (line 40) and never closed. Every stress test ended with `log readers opened: 30000, closed: 0`.

**Why.** `processFile` opens the reader, reads it, and simply returns. There's no `close()` call and no `try`-with-resources, so the file stays open until Java's garbage collector happens to clean it up. If a line threw an error halfway through, it would stay open then too.

**Why it happened every time.** This one has nothing to do with threads. Every file leaked on every run, even on 1 thread. That's why it showed up in every single test while the money problems came and went.

**Fix:** `try`-with-resources. [resource-fix.txt](fixes/resource-fix.txt)

## 2. The pool notes list crashed worker threads

**What happened.** Workers died partway through a file, always on line 63, with a `ConcurrentModificationException`. The trips left in that file were never counted.

**Why.** All the pool notes went into one shared `ArrayList`. Before adding a note, `addWarning` loops through the whole list to check it isn't already there (lines 62 to 66). If another thread adds a note while that loop is running, the list notices it changed underneath the loop and throws. Nothing caught that error, so the worker's job for that file just stopped.



**Fix:** a concurrent set, which checks for duplicates and adds in one step. [warning-fix.txt](fixes/warning-fix.txt)

## 3. Driver totals lost trips

**What happened.** The day's total came out short on almost every run with more than one thread, even when nothing crashed, sometimes by as little as GHS 40.80.

**Why.** Line 49 updates a driver's total in three steps: read the old total, add this trip's share, write the new total back. Two threads working on the same driver can both read the same old total, both add their own trip, and then the second write wipes out the first. One trip's earnings are simply gone. On top of that, a plain `HashMap` can get its insides scrambled if two threads add to it at once.


**Fix:** `ConcurrentHashMap.merge`, which does the read, add and write as one step. [driver-totals-fix.txt](fixes/driver-totals-fix.txt)

## 4. Pool fares lost trips

**What happened.** The pool fares total was sometimes short too.

**Why.** Exactly the same mistake as number 3, on a plain `long`: `poolFares = poolFares + value` (line 52) reads, adds and writes in separate steps, so two threads can overwrite each other.



**Fix:** `AtomicLong.addAndGet`. [pool-fares-fix.txt](fixes/pool-fares-fix.txt)

## 5. Failures were skipped quietly

**What happened.** When something went wrong in a file, the job still printed a total as if the whole day had been settled.

**Why.** Two separate holes:
- A file that couldn't be read was printed to the screen and skipped (lines 56 and 57). The rest of the day was added up without it.
- Any other error, like the crash in number 2 or a line with a bad number, wasn't caught at all. The workers were started with `execute()` (line 72), which gives the caller no way to hear about a failure. The worker died, and `tally` added up whatever had got in before it did.



**Fix:** each file returns a `Future`, and any failure stops the settlement with no total at all. [failure-handling-fix.txt](fixes/failure-handling-fix.txt)

## 6. The one-minute limit was ignored

**What happened.** I never saw this one go wrong in a test. I found it by reading the code.

**Why.** Line 74 waits up to a minute for the workers to finish, but `awaitTermination` only *tells* you whether they finished. It returns `false` if the minute ran out, and the code never looks at that answer. So on a slow day, `tally` would carry on and add up the totals while workers were still writing to them.


**Fix:** check the deadline, and stop the thread pool properly if it passes. [executor-timeout-fix.txt](fixes/executor-timeout-fix.txt)

## 7. Unknown trip types were dropped

**What happened.** This never showed in the stress runs either, because the test data only has standard and pool trips. I found it by reading the code.

**Why.** Lines 48 to 54 check for `STANDARD`, then `POOL`, and have nothing for anything else. A `DELIVERY` line would be read and then ignored: no earnings for the driver and no message. The totals would just be quietly wrong.


**Fix:** an unknown type stops the settlement and names the file and line. [trip-types-refactor.txt](fixes/trip-types-refactor.txt)

## What changed after the fixes

Fixes 2, 3 and 4 made the shared map, list and number safe for many threads. Later I went one step further and removed the sharing completely. Each file is now settled on its own, into its own plain map, and the main thread adds the results together at the end. With nothing shared, none of problems 2, 3 or 4 can come back.
