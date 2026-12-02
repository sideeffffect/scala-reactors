# fs2 guide: concurrency section (excerpt)

> Source: https://github.com/typelevel/fs2/blob/main/site/guide.md (lines 415-470 only: merge, either, concurrently)
> Collected: 2026-12-02
> Published: Unknown

```scala mdoc
Stream.range(0,100).takeWhile(_ < 7).toList
Stream("Alice","Bob","Carol").intersperse("|").toList
Stream.range(1,10).scan(0)(_ + _).toList // running sum
```

### Concurrency

FS2 comes with lots of concurrent operations. The `merge` function runs two streams concurrently, combining their outputs. It halts when both inputs have halted:

```scala mdoc:fail
import cats.effect.IO

Stream(1,2,3).merge(Stream.eval(IO { Thread.sleep(200); 4 })).compile.toVector.unsafeRunSync()
```

Oops, we need a `cats.effect.unsafe.IORuntime` in implicit scope. Let's add that:

```scala mdoc
import cats.effect.IO
import cats.effect.unsafe.implicits.global

Stream(1,2,3).merge(Stream.eval(IO { Thread.sleep(200); 4 })).compile.toVector.unsafeRunSync()
```

The `merge` function supports concurrency. FS2 has a number of other useful concurrency functions like `concurrently` (runs another stream concurrently and discards its output), `interruptWhen` (halts if the left branch produces `true`), `either` (like `merge` but returns an `Either`), and others.

Depending on how you want to halt the resulting stream, you can use either of the three variants of the `merge` method: `mergeHaltR`, `mergeHaltL`, and `mergeHaltBoth`. The resulting stream will terminate whenever the right stream halts, the left stream halts, or the stream on either side halts, respectively:

```scala 
val finite = Stream('a', 'b', 'c', 'd', 'e').covary[IO]
val infinite = Stream.iterate(0)(_ + 1).covary[IO]

// Left --------- Right
finite.mergeHaltL(infinite)     // Terminates
infinite.mergeHaltL(finite)     // Doesn't terminate

finite.mergeHaltR(infinite)     // Doesn't terminate
infinite.mergeHaltR(finite)     // Terminates

finite.mergeHaltBoth(infinite)  // Terminates
infinite.mergeHaltBoth(finite)  // Also terminates
```

Since it is quite common to terminate one stream as soon as the other is finished (as in a producer-consumer environment), there are optimizations over the `merge` variants. `concurrently` is one of them, as it will terminate the resulting stream when the stream on the left halts. The stream on the right will also terminate at that point, discarding its values in the meantime (similar to `finite.mergeHaltL(infinite.drain)`):

```scala mdoc
import cats.effect.std.{Queue, Random}
import scala.concurrent.duration._

def producer(queue: Queue[IO, Option[Int]])(implicit rnd: Random[IO]): Stream[IO, Option[Int]] = 
  Stream
    .repeatEval(Random[IO].betweenInt(100,800))
    .evalTap(n => IO.println(s"Produced: $n"))
    .flatMap(t => Stream.sleep[IO](t.milliseconds) >> Stream.emit(if (t >= 750) None else Some(t)))
    .evalTap(queue.offer)
