# Odo Rides: daily driver settlement

Every evening this program reads the day's trip logs (150 files in `data/`) and works out what each driver earned. Drivers keep 80% of a standard fare and 70% of a pool fare. All amounts are in pesewas.

The code I was given was right on one thread. On more threads it got the totals wrong almost every time, crashed partway through, and never closed the files it read. This repository is the fixed version, and the commit history shows each fix on its own. [FINDINGS.md](FINDINGS.md) explains why each problem happened.

## Where to find things

| What | Where |
|---|---|
| What I saw before changing any code | [DIAGNOSIS.md](DIAGNOSIS.md) |
| The raw stress output behind it | [evidence-before.txt](evidence-before.txt) |
| Why each problem happened | [FINDINGS.md](FINDINGS.md) |
| Evidence for each fix, before and after | [fixes/](fixes/) |
| The improvement I added on top of the brief | [The stress test checks every driver](#the-improvement-the-stress-test-checks-every-driver) |
| The code | [src/main/java](src/main/java) |

## Running it

You need JDK 21 or newer. The program uses no outside libraries. The tests use JUnit, which Maven downloads for you.

```bash
mvn -q compile     # build
mvn test           # run the tests
```

Without Maven, give `javac` every source file:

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
java -cp target/classes BatchTally stress 500 8     # the same, with your own number of runs and threads
java -cp target/classes BatchTally generate         # rebuild data/ and the expected answers (same data every time)
```

## What was wrong and how I fixed it

Each fix went in on its own, with the stress test run before and after. The evidence files hold the exact commands and their output, unedited.

| # | What was wrong | What it did to the money | The fix | Evidence |
|---|---|---|---|---|
| 1 | Log files were opened and never closed | Nothing directly, but open files pile up until no more can be opened | `try`-with-resources closes each reader, even when a thread fails | [resource-fix.txt](fixes/resource-fix.txt) |
| 2 | Pool notes were kept in an `ArrayList`; one thread looped through it while others added to it | Threads crashed partway through a file, and those trips went missing from the total | A concurrent set | [warning-fix.txt](fixes/warning-fix.txt) |
| 3 | Driver totals were updated with a separate get and put on a shared `HashMap` | Two threads could read the same total, and one trip's earnings got lost | `ConcurrentHashMap.merge`, which reads and writes in one step | [driver-totals-fix.txt](fixes/driver-totals-fix.txt) |
| 4 | Pool fares were a plain `long` updated from many threads | The same lost-update problem, for pool fares | `AtomicLong.addAndGet` | [pool-fares-fix.txt](fixes/pool-fares-fix.txt) |
| 5 | A file that failed was printed and skipped, and nobody heard when a worker died | A partial total was reported as if the whole day had settled | Each file returns a `Future`, and any failure stops the settlement | [failure-handling-fix.txt](fixes/failure-handling-fix.txt) |
| 6 | The program waited up to a minute but never checked whether the minute ran out | It could add up a half-finished job | The time limit is enforced and the thread pool is shut down properly | [executor-timeout-fix.txt](fixes/executor-timeout-fix.txt) |
| 7 | A trip type the code didn't know was quietly left out | A delivery trip would vanish from the totals | An unknown type stops the settlement and names the file and line | [trip-types-refactor.txt](fixes/trip-types-refactor.txt) |

Fixes 2, 3 and 4 made the shared totals safe for many threads. Later I removed the sharing completely: each file now gets its own result, and the results are added up at the end. That's why those concurrent types are no longer in the code. The evidence files show each fix as it was at the time.

## The improvement: the stress test checks every driver

The original stress test checked only three numbers for the whole day: the grand total, the pool fares, and how many pool notes there were. If a trip was paid to the wrong driver, all three still matched and the test passed, even though one driver was underpaid and another overpaid.

Now `generate` also saves what each driver should get, in `data/EXPECTED_BY_DRIVER.txt`. The stress test compares every driver on every run and names anyone who is off:

```
run 0: grand 31961066 (expected 31961066), pool fares 2916834 (expected 2916834), pool settlement notes 662 (expected 662), wrong drivers: DRIVER_03 got 2675931 (expected 2679341), DRIVER_07 got 2760551 (expected 2757141)
```

That line comes from a copy of the data where one standard trip was moved from DRIVER_03 to DRIVER_07. The old stress test called that run correct. Both runs are in [per-driver-check.txt](fixes/per-driver-check.txt).

Two smaller checks came with it:

- Pool notes are compared one by one against `data/EXPECTED_POOL_NOTES.txt`, not just counted.
- `stress` exits with code 1 if any run is wrong or a log reader was left open.

The trip logs and `EXPECTED.txt` haven't changed, so the before evidence still lines up with today's output.

## How the code is laid out

The code is grouped by feature:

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
    SettlementCoordinator.java          settles the files in parallel and adds up the results
    SettlementException.java            the day couldn't be settled
    WorkerCrashedException.java         a worker hit a bug, as opposed to a bad file or running out of time
  com/odorides/tools/                 things for checking the program
    StressHarness.java                  settles the day many times and checks each result
    StressResult.java                   what a stress test found
    DataGenerator.java                  makes the sample data and works out the right answers
    ExpectedAnswers.java                saves and loads those right answers

src/test/java/                        JUnit tests, in the same packages as the code they test
```

## How a settlement runs

A normal run uses 8 worker threads for the 150 files. Each worker takes a file, works out what each driver earned from that file alone, hands the result back, and takes the next file. Workers never share numbers, so they can't get in each other's way.

The main thread adds the results together. If any file fails, if the minute runs out, or if there are no logs at all, nothing is printed except the error. You get the whole day or nothing.
