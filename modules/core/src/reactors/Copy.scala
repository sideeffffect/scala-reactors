package reactors

/** How [[Port.take]] copies a message, so that a reader can change its copy (LF `mutable input`)
  * and no other reader sees the change. Deep for arrays and collections of mutable values.
  */
@caps.assumeSafe
trait Copy[T]:
  def copy(v: T): T

@caps.assumeSafe
object Copy:

  /** The value itself: for immutable types, `given Copy[Point] = Copy.immutable`. */
  def immutable[T]: Copy[T] = v => v

  given int: Copy[Int] = immutable
  given long: Copy[Long] = immutable
  given double: Copy[Double] = immutable
  given float: Copy[Float] = immutable
  given short: Copy[Short] = immutable
  given byte: Copy[Byte] = immutable
  given char: Copy[Char] = immutable
  given boolean: Copy[Boolean] = immutable
  given string: Copy[String] = immutable
  given unit: Copy[Unit] = immutable
  given duration: Copy[Duration] = immutable

  given option[A](using c: Copy[A]): Copy[Option[A]] = _.map(c.copy)
  given vector[A](using c: Copy[A]): Copy[Vector[A]] = _.map(c.copy)
  given list[A](using c: Copy[A]): Copy[List[A]] = _.map(c.copy)

  /** A new array; its elements are copied too. */
  given array[A](using c: Copy[A]): Copy[Array[A]] = v =>
    val a = v.clone()
    var i = 0
    while i < a.length do
      a(i) = c.copy(a(i))
      i += 1
    a
