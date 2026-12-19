package reactors

import language.experimental.safe

// The top-level functions of the DSL. This file is compiled in safe mode, so safe code (generated
// LF code) may call them: a top-level definition cannot be marked `@caps.assumeSafe`.

/** Time literals: `10.ms`, `1.sec`. */
extension (n: Long)
  def ns: Duration = Duration.nanos(n)
  def us: Duration = Duration.nanos(n * 1000L)
  def ms: Duration = Duration.nanos(n * 1000000L)
  def sec: Duration = Duration.nanos(n * 1000000000L)
  def minutes: Duration = Duration.nanos(n * 60000000000L)
  def hours: Duration = Duration.nanos(n * 3600000000000L)
  def days: Duration = Duration.nanos(n * 86400000000000L)
  def weeks: Duration = Duration.nanos(n * 604800000000000L)

extension (n: Int)
  def ns: Duration = Duration.nanos(n.toLong)
  def us: Duration = Duration.nanos(n * 1000L)
  def ms: Duration = Duration.nanos(n * 1000000L)
  def sec: Duration = Duration.nanos(n * 1000000000L)
  def minutes: Duration = Duration.nanos(n * 60000000000L)
  def hours: Duration = Duration.nanos(n * 3600000000000L)
  def days: Duration = Duration.nanos(n * 86400000000000L)
  def weeks: Duration = Duration.nanos(n * 604800000000000L)
