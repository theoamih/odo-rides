# Odo Rides — Initial Diagnosis

## What I did first

Before touching any file, I compiled the program exactly as I received it and ran the stress command from the project README. The stress harness runs the whole settlement job many times in a row and checks each result against the known correct answer, so it shows how often the job goes wrong.

I first ran it with its default settings (200 jobs, 16 threads). Every single job came out wrong. That made me wonder whether the problem had to do with several threads working at the same time, so I ran the stress test 4 times for each of 1, 2, 4 and 16 threads, 200 jobs each time. I had the command line write the output straight into `evidence-before.txt`, so nothing in it was copied or typed by hand.

```bash
javac -d target/classes src/main/java/BatchTally.java

java -cp target/classes BatchTally stress 200 1     # 1 thread, run 4 times
java -cp target/classes BatchTally stress 200 2     # 2 threads, run 4 times
java -cp target/classes BatchTally stress 200 4     # 4 threads, run 4 times
java -cp target/classes BatchTally stress 200 16    # 16 threads (the default), run 4 times
```

## What I saw

Each row below adds up the 4 stress tests for one thread count, so each row is 800 jobs. The output of all 16 stress tests is in `evidence-before.txt`.

| Threads | Jobs | Wrong | Wrong with a crash | Wrong with no crash | Correct |
|---:|---:|---:|---:|---:|---:|
| 1 | 800 | 0 (0%) | 0 (0%) | 0 (0%) | 800 (100%) |
| 2 | 800 | 798 (99.8%) | 49 (6.1%) | 749 (93.6%) | 2 (0.2%) |
| 4 | 800 | 800 (100%) | 108 (13.5%) | 692 (86.5%) | 0 (0%) |
| 16 | 800 | 800 (100%) | 109 (13.6%) | 691 (86.4%) | 0 (0%) |

- **Wrong** means the job's result didn't match the correct answer: the total earned by drivers, the pool fares or the number of settlement notes was off.
- **Wrong with a crash** means one of the threads hit an error and quit partway through, and the job still finished and reported a total.
- **Wrong with no crash** means the job finished normally, with no error message, and still gave the wrong result.
- **Correct** means all three of those matched.

The harness only checks those three things. It does not check each driver's own total or what the settlement notes say, so a job could pass while individual drivers are still wrong.

What this shows:

- **With 1 thread, all 800 jobs matched the correct answer.** So for this data, the calculation works when one thread does all the work.
- **With 2 or more threads, almost every job was wrong.** Out of 2,400 jobs on 2, 4 and 16 threads, only 2 came out right, both with 2 threads. This is the failure that **only appears under load**. Every job read the same 150 files; the only thing I changed was the number of threads. So "under load" here means several threads running at the same time, not more data.
- **Most wrong jobs gave no sign of it.** Between 86% and 94% of jobs, depending on the thread count, finished normally with no error and still reported the wrong amount. On a real payday, nobody would know anything had gone wrong.
- **Crashes are intermittent.** A crash means one of the threads hit an error and stopped partway through. It happened in some jobs and not others: 6% of jobs with 2 threads, and about 13.5% with 4 or 16 threads. Going from 4 to 16 threads made no real difference.

For each stress test, the harness also prints the details of the first 10 jobs that came out wrong or had a crash. Across the 12 stress tests on 2, 4 and 16 threads, that gave me 120 wrong jobs to look at in detail. In all 120:

- the total earned by drivers (the "grand" figure in the output) was too low, never too high, so if finance paid drivers from these figures, every mistake would underpay them;
- the number of settlement notes was short, between 51 and 654 instead of 662.

The pool fare total was different. It was exactly right in 73 of the 120 and wrong in the rest, mostly in the jobs that crashed (35 of the 37 crashed jobs had it wrong). Pool trips are much rarer than standard trips, which may be why that number breaks less often.

The program never closed any of the trip log readers it opened. At the end of each stress test, the harness reports how many log readers were opened and closed. In every one of the 16 stress tests, 30,000 were opened (200 jobs × 150 files) and none were closed, 480,000 in total. This happened with 1 thread too, when every result was correct. It is the one **deterministic** failure: it happens every time. I think it explains the brief's complaint that the job "starts failing to read new trip files after a while", because readers that are never closed can keep holding on to their files, and the computer only has room for so many open files at once.

## Business risk

From most to least dangerous for Odo:

1. **Crashes (most dangerous).** Sometimes one of the threads hits an error and stops working, but the job keeps going and still reports a total as if nothing happened. This happened in 6% of jobs with 2 threads and about 13.5% with 4 or 16 threads. These jobs were usually short by a lot. The worst one (16 threads, Run 4, line `run 2`) was GHS 240,687.92 short, about three quarters of the day's earnings. Crashes this frequent make the settlement job unstable. If finance can't trust it, payouts get held up while totals are checked or rerun, and drivers who are paid late or wrongly may leave.

2. **Wrong totals with no crash.** With 2, 4 or 16 threads, this happened in 2,132 of 2,400 jobs (89%). The job finishes normally and looks like a successful run, but the totals are wrong. If finance paid drivers from them, drivers would be underpaid. The smallest one I saw (2 threads, Run 2, line `run 8`) reported 31,956,986 pesewas instead of 31,961,066, which is only GHS 40.80 short. That is about 0.013% of the expected total, small enough to slip past a manual spot-check, especially if finance only checks a few drivers.

3. **Log readers never closed.** This doesn't change any amounts today, but every job leaves its log readers open. As the number of trip files grows, the job could eventually be unable to open new ones and fail to settle at all.


