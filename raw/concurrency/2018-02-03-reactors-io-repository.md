# Reactors.IO repository: README and Scheduler API

> Source: https://github.com/reactors-io/reactors (shallow clone, last commit 2018-02-03, 258 stars, not archived; files README.md, reactors-core/shared/src/main/scala/io/reactors/Scheduler.scala, reactors-core/jvm/src/main/scala/io/reactors/JvmScheduler.scala)
> Collected: 2026-12-02
> Published: 2018-02-03 (last commit)

## README.md

CI service | Status | Description
-----------|--------|------------
Travis | [![Build Status](https://travis-ci.org/reactors-io/reactors.png?branch=master)](https://travis-ci.org/reactors-io/reactors) | Linux container tests
Maven | [![Maven Artifact](https://img.shields.io/maven-central/v/io.reactors/reactors_2.11.svg)](http://mvnrepository.com/artifact/io.reactors/reactors_2.11/0.7) | Artifact on Maven

<img src='reactress-title-96.png'></img>

[Reactors.IO](http://reactors.io) is a concurrent, distributed programming framework based
on asynchronous event streams.

- [documentation](http://reactors.io/learn/)
- [FAQ](http://reactors.io/faq/)
- [download page](http://reactors.io/download/)


# Usage

Add the following line to your SBT project definition:

```
libraryDependencies ++= Seq("io.reactors" %% "reactors" % "0.8")
```

Then, import the `io.reactors` package in your project:

```
import io.reactors._
```

Alternatively, you can download the artifact from
[Maven](https://repo1.maven.org/maven2/com/storm-enroute/reactors-core_2.11/).
To learn how to write reactor-based programs,
please read the [tutorial](http://reactors.io/tutorialdocs/reactors/).


# Contributing

You will need to install [SBT](http://www.scala-sbt.org) build tool on your system.
Once you do that, go to your project folder, and run:

```
$ sbt
```

Within the `sbt` shell, you can compile the code:

```
> compile
```

You can start continuous compilation whenever your code changes:

```
> ~compile
```

After making changes, submit a pull request to the
[reactors repo at GitHub](https://github.com/reactors-io/reactors).
Tests will be run automatically, and your contribution will be reviewed.
If you want to run tests locally, run `test` or `testOnly <name-of-test>`
in the SBT shell.


# Discussion

Room on Gitter chat: [![Join the chat at https://gitter.im/reactors-io/reactors](https://badges.gitter.im/reactors-io/reactors.svg)](https://gitter.im/reactors-io/reactors?utm_source=badge&utm_medium=badge&utm_campaign=pr-badge&utm_content=badge)

Mailing list: [Google Groups](https://groups.google.com/forum/#!forum/reactors-io)

Twitter: [Reactors.IO](https://twitter.com/reactors_io)

## Top-level modules

- build.sbt
- cross.conf
- dependencies.conf
- LICENSE
- project
- reactors
- reactors-common
- reactors-container
- reactors-core
- reactors-debugger
- reactors-extra
- reactors-http
- reactors-protocol
- reactors-remote
- reactress-title-96.png
- README.md
- sbt
- sbt-launch.jar
- scalastyle-config.xml
- tools
- version.sbt

## Scheduler.scala (lines 1-113)

```scala
package io.reactors



import io.reactors.concurrent._



/** An object that schedules reactors for execution.
 *
 *  After a reactor is instantiated, its reactor frame is assigned a scheduler by the
 *  reactor system.
 *  A reactor that is assigned a specific scheduler will always be executed on that
 *  same scheduler.
 *
 *  After creating a reactor, every reactor system will first call the `initSchedule`
 *  method on the reactor frame.
 *  Then, the reactor system will call the `schedule` method every time there are events
 *  ready for the reactor.
 *
 *  '''Note:'''
 *  Clients never invoke `Scheduler` operations directly,
 *  but can implement their own scheduler if necessary.
 *
 *  @see [[org.reactors.ReactorSystem]]
 */
trait Scheduler {
  /** Notifies a reactor frame that it should be executed.
   *  Clients never call this method directly.
   *
   *  This method uses the reactor frame to flush messages from its event queue
   *  and propagate events through the reactor.
   *
   *  @param frame      the reactor frame to schedule
   */
  def schedule(frame: Frame): Unit

  /** Tells the scheduler to start listening to schedule requests for the reactor frame.
   *  Clients never call this method directly.
   *
   *  By default, assigns the default scheduler state to the `schedulerState` field in
   *  the reactor frame.
   *
   *  @param frame      the reactor frame to start scheduling
   */
  def initSchedule(frame: Frame): Unit = {
    frame.schedulerState = newState(frame)
  }

  /** Called immediately before a reactor frame begins an execution batch.
   */
  def preschedule(system: ReactorSystem): Unit = {}

  /** Called immediately after a reactor frame completes an execution batch.
   *
   *  Optionally unschedules and runs some number of frames previously scheduled.
   *
   *  This method by default does nothing, but may be overridden for performance
   *  purposes.
   */
  def postschedule(system: ReactorSystem, t: Throwable): Unit = {}

  /** Creates an `State` object for the reactor frame.
   *
   *  @param frame       the reactor frame
   *  @return            creates a fresh scheduler info object
   */
  protected def newState(frame: Frame): Scheduler.State = new Scheduler.State.Default {}
}


/** Companion object for creating standard reactor schedulers.
 */
object Scheduler {

  /** Superclass for the information objects that a scheduler attaches to a reactor
   *  frame.
   */
  trait State {
    /** Called when a batch of events are about to be handled.
     *  
     *  @param frame    the reactor frame
     */
    def onBatchStart(frame: Frame): Unit = {
    }

    /** Called just before an event gets scheduled.
     *  
     *  @param frame    the reactor frame
     *  @return         `true` if scheduler can consume more events, `false` otherwise
     */
    def onBatchEvent(frame: Frame): Boolean
  }

  object State {
    /** The default info object implementation.
     */
    trait Default extends State {
      @volatile var allowedBudget: Long = _

      override def onBatchStart(frame: Frame): Unit = {
        allowedBudget = frame.reactorSystem.bundle.schedulerConfig.defaultBudget
      }

      def onBatchEvent(frame: Frame): Boolean = {
        allowedBudget -= 1
        allowedBudget > 0
      }
    }
  }

  /** Forwards all scheduling calls to a different scheduler.
   */
```

## JvmScheduler.scala (doc comments and lazy vals, lines 1-215)

```scala
  /** Scheduler that shares the global Scala execution context.
  lazy val globalExecutionContext: Scheduler =
  /** Default fork/join pool instance used by the default scheduler.
  lazy val defaultForkJoinPool: ForkJoinPool = new ReactorForkJoinPool
  /** Default reactor scheduler.
  lazy val default: Scheduler = new Executed(defaultForkJoinPool)
  /** A scheduler that always starts a reactor on a dedicated thread.
  lazy val newThread: Scheduler = new Dedicated.NewThread(true)
  /** A scheduler that reuses (piggybacks) the current thread to run the reactor.
   *  Until the reactor terminates, the current thread is blocked and cannot be used any
   *  more.
   *  This scheduler cannot be used to start reactors from within another reactor,
   *  and is typically used to turn the application main thread into a reactor.
   *  @see [[org.reactors.JvmScheduler.Dedicated.Piggyback]]
  lazy val piggyback: Scheduler = new Dedicated.Piggyback()
  /** A `Scheduler` that reuses the target Java `Executor`.
```
