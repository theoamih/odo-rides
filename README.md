# Odo Rides: daily driver settlement

At the end of each day, this program reads the day's trip logs (150 files in `data/`) and works out what each driver earned so they can be paid. Drivers keep 80% of a standard fare and 70% of a pool fare. Every amount is in pesewas.

The version I inherited worked fine with one thread, but with several threads it came up short almost every time, crashed partway through, and never closed the files it read. This repository is the fixed version, and the commit history shows how it got there, one fix at a time.

## Where to find things

| What | Where |
|---|---|
| What I saw before changing any code | [DIAGNOSIS.md](DIAGNOSIS.md) |
| The raw stress output behind it | [evidence-before.txt](evidence-before.txt) |
| Evidence for each fix, before and after | [fixes/](fixes/) |
| The improvement I added on top of the brief | [The stress test now checks every driver](#the-stress-test-now-checks-every-driver) |
| The code | [src/main/java](src/main/java) |

## Running it

You need JDK 21 or newer. There are no outside libraries.

Build it with Maven:

```bash
mvn -q compile
```

Or with plain `javac`. The code is split across several files now, so give it all of them:

```powershell
# PowerShell
javac -d target/classes (Get-ChildItem -Recurse -Filter *.java src/main/java).FullName
```

```bash
# bash
javac -d target/classes $(find src/main/java -name '*.java')
```

Then:

```bash
java -cp target/classes BatchTally run              # settle the day and print each driver's earnings
java -cp target/classes BatchTally stress           # settle it 200 times on 16 threads and check every result
java -cp target/classes BatchTally stress 500 8     # same, with your own number of runs and threads
java -cp target/classes BatchTally generate         # rebuild data/ and the expected answers (same seed, same data)
```

## What was wrong, and what fixed it

Each fix went in on its own, with the stress test run before and after. The evidence files hold the exact commands and their unedited output.

| # | What was wrong | What it did to the money | The fix | Evidence |
|---|---|---|---|---|
| 1 | Log files were opened and never closed | Nothing directly, but open files pile up until new ones can't be opened | `try`-with-resources closes each reader, even when a thread fails | [resource-fix.txt](fixes/resource-fix.txt) |
| 2 | Pool notes lived in an `ArrayList`; one thread looped through it while others added to it | Threads crashed partway through a file, and those trips went missing from the total | A concurrent set, which refuses duplicates on its own | [warning-fix.txt](fixes/warning-fix.txt) |
| 3 | Driver totals were updated with a separate get and put on a shared `HashMap` | Two threads could read the same total, and one trip's earnings got overwritten | `ConcurrentHashMap.merge`, which does the read and the write in one step | [driver-totals-fix.txt](fixes/driver-totals-fix.txt) |
| 4 | Pool fares were a plain `long` updated from many threads | Same lost-update problem, for pool fares | `AtomicLong.addAndGet` | [pool-fares-fix.txt](fixes/pool-fares-fix.txt) |
| 5 | A failed file was printed and skipped, and the coordinator never heard about dead workers | A partial total was reported as if the day had settled | Each file returns a `Future`; any failure stops the whole settlement | [failure-handling-fix.txt](fixes/failure-handling-fix.txt) |
| 6 | The one-minute wait was there, but nobody checked whether it ran out | It could add up a half-finished job | The deadline is enforced and the thread pool is stopped properly | [executor-timeout-fix.txt](fixes/executor-timeout-fix.txt) |
| 7 | A trip type the code didn't know was silently left out | A delivery trip would simply vanish from the totals | Unknown types stop the settlement with the file and line | [trip-types-refactor.txt](fixes/trip-types-refactor.txt) |

One thing surprised me. The stress test made crashes look fairly rare, about 1 job in 7, but the crashes bunched up in the first few jobs of each test, while Java was still warming up. A real daily run is always a cold start. Before fix 2, ten normal runs crashed more than 500 times between them, every crash from the same line. Part 1 of [warning-fix.txt](fixes/warning-fix.txt) shows this.

## The stress test now checks every driver

This is the one thing I added beyond the brief.

The original stress test only checked three numbers for the whole day: the grand total, the pool fares, and how many pool notes there were. If a trip was paid to the wrong driver, all three would still be right, so the test passed while one driver got too little and another too much. For a payroll job, that's the mistake that actually reaches people.

Now `generate` also writes `data/EXPECTED_BY_DRIVER.txt`, with what each driver should get. Like the other expected answers, it's worked out separately from the settlement code. The stress test compares every driver on every run. When any driver is off, the run counts as wrong, and the output names them:

```
run 0: grand 31961066 (expected 31961066), pool fares 2916834 (expected 2916834), pool settlement notes 662 (expected 662), wrong drivers: DRIVER_03 got 2675931 (expected 2679341), DRIVER_07 got 2760551 (expected 2757141)
```

That line comes from a copy of the data where one standard trip was moved from DRIVER_03 to DRIVER_07. The test from before this change called that run correct. [per-driver-check.txt](fixes/per-driver-check.txt) has both runs.

The trip logs and `EXPECTED.txt` didn't change, so the before evidence still compares line for line. The only new output is one summary line, `--- runs where a driver's own total was wrong: N`.

## How the code is laid out

The code is grouped by feature, so everything about one thing lives in one place:

```
src/main/java/
  BatchTally.java                     the command line: run, stress, generate
  com/odorides/trip/                  what a trip is
    TripType.java                       STANDARD, POOL
    Trip.java                           one trip: driver, trip id, type, fare
  com/odorides/triplog/               the log file format
    TripLogs.java                       finds the files, reads them, turns lines into trips
  com/odorides/settlement/            working out the money
    Settlement.java                     a finished result, plus the pay rules
    SettlementCoordinator.java          runs the files in parallel and adds up the results
    SettlementException.java            "this day couldn't be settled"
  com/odorides/tools/                 things for checking the program
    StressHarness.java                  settles the day many times and checks each result
    DataGenerator.java                  makes the sample data and the expected answers, overall and per driver
```

This is how a settlement runs:

1. `SettlementCoordinator` lists the log files and hands each one to a worker thread.
2. Each worker reads its file with `TripLogs` and settles just that file into its own `Settlement`.
3. Each worker hands its finished `Settlement` back through a `Future`.
4. The coordinator adds them together, one at a time, on its own thread.
5. If any file failed, or time ran out, there's no total at all, only the error.

## Adding deliveries

Odo is about to add deliveries as a third kind of trip. Here's what happens when someone does:

1. **Add `DELIVERY` to [TripType](src/main/java/com/odorides/trip/TripType.java).**
2. **The build fails** in `Settlement.driverShare` with "the switch expression does not cover all possible input values", and it keeps failing until someone decides what share delivery drivers keep. Part 5 of [trip-types-refactor.txt](fixes/trip-types-refactor.txt) shows this happening.
3. **Decide whether deliveries belong in the pool report.** They don't unless you say so, because the pool report only counts `POOL` trips.
4. **Teach `DataGenerator` to make delivery trips** and their expected answers, so the stress test covers them too.

Before step 1 is done, a delivery line in a log doesn't get quietly skipped. It stops the settlement with `unknown trip type: DELIVERY`, along with the file and line.
