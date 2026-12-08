package reactors

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import scala.compiletime.{erasedValue, summonFrom}
import scala.deriving.Mirror

/** Serialization of values that cross a federate boundary. A link needs one at compile time. Case
  * classes, enums and sealed traits get one with `derives Codec` (or `Codec.derived`); tuples,
  * `Option`, `List` and `Vector` of encodable values have one.
  */
@caps.assumeSafe
trait Codec[T]:
  def encode(v: T): Array[Byte]
  def decode(bytes: Array[Byte]): T

@caps.assumeSafe
object Codec:
  def apply[T](using c: Codec[T]): Codec[T] = c

  def instance[T](enc: T => Array[Byte], dec: Array[Byte] => T): Codec[T] = new Codec[T]:
    def encode(v: T): Array[Byte] = enc(v)
    def decode(bytes: Array[Byte]): T = dec(bytes)

  /** A codec through another type, for example a case class through a String. */
  def via[A, T](to: T => A, from: A => T)(using c: Codec[A]): Codec[T] =
    instance(v => c.encode(to(v)), b => from(c.decode(b)))

  given Codec[Int] =
    instance(v => ByteBuffer.allocate(4).putInt(v).array, ByteBuffer.wrap(_).getInt)
  given Codec[Long] =
    instance(v => ByteBuffer.allocate(8).putLong(v).array, ByteBuffer.wrap(_).getLong)
  given Codec[Double] =
    instance(v => ByteBuffer.allocate(8).putDouble(v).array, ByteBuffer.wrap(_).getDouble)
  given Codec[Float] =
    instance(v => ByteBuffer.allocate(4).putFloat(v).array, ByteBuffer.wrap(_).getFloat)
  given Codec[Short] =
    instance(v => ByteBuffer.allocate(2).putShort(v).array, ByteBuffer.wrap(_).getShort)
  given Codec[Byte] = instance(v => Array(v), _(0))
  given Codec[Char] =
    instance(v => ByteBuffer.allocate(2).putChar(v).array, ByteBuffer.wrap(_).getChar)
  given Codec[Boolean] = instance(v => Array(if v then 1.toByte else 0.toByte), _(0) != 0)
  given Codec[String] = instance(_.getBytes(UTF_8), String(_, UTF_8))
  given Codec[Unit] = instance(_ => Array.emptyByteArray, _ => ())
  given Codec[Duration] = via[Long, Duration](_.toNanos, Duration.nanos)

  given option[A](using c: Codec[A]): Codec[Option[A]] = instance(
    {
      case None    => Array(0.toByte)
      case Some(a) => 1.toByte +: c.encode(a)
    },
    b => if b(0) == 0 then None else Some(c.decode(b.drop(1)))
  )

  given vector[A](using c: Codec[A]): Codec[Vector[A]] =
    instance(as => Frames.write(as.map(c.encode)), b => Frames.read(b).map(c.decode))

  given list[A](using c: Codec[A]): Codec[List[A]] = via[Vector[A], List[A]](_.toVector, _.toList)

  /** Tuples of encodable values. */
  inline given tuple[T <: Tuple](using m: Mirror.ProductOf[T]): Codec[T] = derived[T]

  /** A codec for a case class, an enum or a sealed trait whose fields (or cases) have codecs:
    * `final case class P(x: Int, s: String) derives Codec`. A product is the frames of its fields;
    * a sum is the ordinal of its case and the frame of the case.
    */
  inline def derived[T](using m: Mirror.Of[T]): Codec[T] = inline m match
    case p: Mirror.ProductOf[T] => product(p, codecsOf[p.MirroredElemTypes])
    case s: Mirror.SumOf[T]     => sum(s, codecsOf[s.MirroredElemTypes])

  /** The codecs of the fields or cases: a given one, or a derived one (the cases of a sum). */
  private inline def codecsOf[E <: Tuple]: List[Any] = inline erasedValue[E] match
    case _: EmptyTuple => Nil
    case _: (h *: t)   => codecFor[h] :: codecsOf[t]

  private inline def codecFor[A]: Codec[A] = summonFrom {
    case c: Codec[A]     => c
    case m: Mirror.Of[A] => derived[A](using m)
  }

  private def product[T](m: Mirror.ProductOf[T], cs: List[Any]): Codec[T] =
    val codecs = cs.toVector.map(_.asInstanceOf[Codec[Any]])
    instance(
      v =>
        val fields = v.asInstanceOf[Product].productIterator.toVector
        Frames.write(fields.zip(codecs).map((f, c) => c.encode(f)))
      ,
      b =>
        val fields = Frames.read(b).zip(codecs).map((f, c) => c.decode(f))
        m.fromProduct(Tuple.fromArray(fields.map(_.asInstanceOf[Object]).toArray))
    )

  private def sum[T](m: Mirror.SumOf[T], cs: List[Any]): Codec[T] =
    val codecs = cs.toVector.map(_.asInstanceOf[Codec[Any]])
    instance(
      v =>
        val i = m.ordinal(v)
        Frames.write(Vector(summon[Codec[Int]].encode(i), codecs(i).encode(v)))
      ,
      b =>
        val parts = Frames.read(b)
        codecs(summon[Codec[Int]].decode(parts(0))).decode(parts(1)).asInstanceOf[T]
    )

  /** Length-prefixed byte arrays: a count, then each length and its bytes. */
  private object Frames:
    def write(parts: Vector[Array[Byte]]): Array[Byte] =
      val out = ByteArrayOutputStream()
      val head = ByteBuffer.allocate(4)
      out.write(head.putInt(parts.size).array)
      parts.foreach { p =>
        out.write(ByteBuffer.allocate(4).putInt(p.length).array)
        out.write(p)
      }
      out.toByteArray

    def read(b: Array[Byte]): Vector[Array[Byte]] =
      val buf = ByteBuffer.wrap(b)
      Vector.fill(buf.getInt) {
        val a = new Array[Byte](buf.getInt)
        val _ = buf.get(a)
        a
      }
