package reactors.lf

import language.experimental.safe

/** Lingua Franca AST, after the Xtext grammar `LinguaFranca.xtext` (lf-lang commit f98cfbe).
  *
  * Equality conventions:
  *   - Source positions ([[Pos]]) live in a second parameter list, so `==`, `hashCode` and pattern
  *     matching ignore them.
  *   - [[Code]] compares by its [[Code.normalized]] text (indentation-insensitive).
  *   - Leading comments are part of the structure and are compared.
  *   - Optional delimiters (`;`, trailing commas, `(a) -> b` parentheses) are not kept.
  */

/** 1-based source position. */
final case class Pos(line: Int, column: Int) derives CanEqual

object Pos:
  val none: Pos = Pos(0, 0)

/** A comment, verbatim with its delimiters (`//`, `#`, `/* */` or `'''`).
  *
  * An element's `comments` are the comments on the lines before it, then at most one `trailing`
  * comment that follows it on its last line.
  */
final case class Comment(text: String, trailing: Boolean = false)

/** Target code between `{=` and `=}`. `raw` is the exact inner text. */
final case class Code(raw: String):
  lazy val normalized: String = Code.normalize(raw)
  override def equals(that: Any): Boolean = that match
    case c: Code => c.normalized == normalized
    case _       => false
  override def hashCode: Int = normalized.hashCode

object Code:
  /** Strip trailing whitespace on each line, leading whitespace of the first line (it follows
    * `{=`), the common indentation of the other non-blank lines, and blank lines at both ends.
    */
  def normalize(raw: String): String =
    val lines = raw.split("\n", -1).toList.map(_.replaceAll("\\s+$", ""))
    val first = lines.head.dropWhile(_.isWhitespace)
    val rest = lines.tail
    val indents = rest.filter(_.nonEmpty).map(_.takeWhile(_.isWhitespace))
    val common = indents.reduceOption(commonPrefix).getOrElse("")
    val all = first :: rest.map(l => if l.isEmpty then l else l.drop(common.length))
    all.dropWhile(_.isEmpty).reverse.dropWhile(_.isEmpty).reverse.mkString("\n")

  private def commonPrefix(a: String, b: String): String =
    a.zip(b).takeWhile(_ == _).map(_._1).mkString

// ---------------------------------------------------------------- model

final case class Model(
    target: Option[TargetDecl],
    imports: List[Import],
    preambles: List[Preamble],
    reactors: List[Reactor],
    trailingComments: List[Comment] = Nil
)

/** `attributes`: an extension of this project (upstream has none on `target`), for `@allow`. */
final case class TargetDecl(
    name: String,
    config: Option[KeyValues],
    comments: List[Comment] = Nil,
    attributes: List[Attribute] = Nil
)(val pos: Pos = Pos.none)

final case class KeyValues(pairs: List[KeyValue])

/** `key` is a kebab-case name (`build-type`) or a quoted string, kept verbatim. */
final case class KeyValue(key: String, value: Element)

enum Element:
  case Pairs(kv: KeyValues)
  case Array(elements: List[Element])
  case Lit(literal: Literal)
  case TimeValue(time: Time)

  /** Bare identifier or file system path, verbatim (`debug`, `../include/x.h`). */
  case Path(path: String)

/** `attributes`: an extension of this project (upstream has none on `import`), for `@allow`. */
final case class Import(
    reactors: List[ImportedReactor],
    source: ImportSource,
    comments: List[Comment] = Nil,
    attributes: List[Attribute] = Nil
)(val pos: Pos = Pos.none)

final case class ImportedReactor(name: String, alias: Option[String])

enum ImportSource:
  /** `from "file.lf"`; the path without quotes. */
  case File(path: String)

  /** `from <package/path>`; the path verbatim. */
  case Package(path: String)

enum Visibility derives CanEqual:
  case Private, Public

enum ReactorKind derives CanEqual:
  case Plain, Main, Federated

final case class Reactor(
    attributes: List[Attribute],
    kind: ReactorKind,
    realtime: Boolean,
    name: Option[String],
    typeParams: List[TypeParam],
    params: List[Parameter],
    host: Option[String],
    superClasses: List[String],
    members: List[Member],
    comments: List[Comment] = Nil,
    trailingComments: List[Comment] = Nil
)(val pos: Pos = Pos.none)

enum TypeParam:
  /** One or more identifiers, e.g. `T`. */
  case Ids(ids: List[String])
  case CodeParam(code: Code)

final case class Parameter(
    attributes: List[Attribute],
    name: String,
    tpe: Option[Type],
    init: Option[Initializer]
)

final case class Attribute(name: String, params: List[AttrParam])

/** `name = value`, a bare `value`, or a bare `name` (both set / only value / only name). */
final case class AttrParam(name: Option[String], value: Option[Literal | Time])

// ---------------------------------------------------------------- members

/** A reactor or mode body element. Bodies keep members in source order. */
sealed trait Member:
  def pos: Pos
  def comments: List[Comment]

final case class Preamble(
    visibility: Option[Visibility],
    code: Code,
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class StateVar(
    attributes: List[Attribute],
    reset: Boolean,
    name: String,
    tpe: Option[Type],
    init: Option[Initializer],
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class Method(
    const: Boolean,
    name: String,
    args: List[MethodArg],
    returnType: Option[Type],
    code: Code,
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class MethodArg(name: String, tpe: Option[Type])

final case class Input(
    attributes: List[Attribute],
    mutable: Boolean,
    width: Option[WidthSpec],
    name: String,
    tpe: Option[Type],
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class Output(
    attributes: List[Attribute],
    width: Option[WidthSpec],
    name: String,
    tpe: Option[Type],
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class Timer(
    attributes: List[Attribute],
    name: String,
    offset: Option[Expr],
    period: Option[Expr],
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

enum ActionOrigin:
  case Logical, Physical

final case class Action(
    attributes: List[Attribute],
    origin: Option[ActionOrigin],
    name: String,
    minDelay: Option[Expr],
    minSpacing: Option[Expr],
    /** Policy string literal, verbatim with quotes. */
    policy: Option[String],
    tpe: Option[Type],
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class Watchdog(
    attributes: List[Attribute],
    name: String,
    timeout: Expr,
    effects: List[Effect],
    code: Code,
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class Instantiation(
    attributes: List[Attribute],
    name: String,
    width: Option[WidthSpec],
    reactorClass: String,
    typeArgs: List[Type],
    args: List[Assignment],
    host: Option[String],
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class Assignment(param: String, init: Initializer)

final case class Connection(
    attributes: List[Attribute],
    left: List[VarRef],
    /** `(a, b)+ -> ...` */
    iterated: Boolean,
    /** `~>` */
    physical: Boolean,
    right: List[VarRef],
    delay: Option[Expr],
    /** Serializer string literal, verbatim with quotes. */
    serializer: Option[String],
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class Reaction(
    attributes: List[Attribute],
    mutation: Boolean,
    name: Option[String],
    triggers: List[Trigger],
    sources: List[VarRef],
    effects: List[Effect],
    code: Option[Code],
    lateness: Option[Lateness],
    deadline: Option[Deadline],
    comments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

final case class Mode(
    initial: Boolean,
    name: Option[String],
    members: List[Member],
    comments: List[Comment] = Nil,
    trailingComments: List[Comment] = Nil
)(val pos: Pos = Pos.none)
    extends Member

enum Trigger:
  case Startup, Shutdown, Reset
  case Ref(ref: VarRef)

enum TransitionKind derives CanEqual:
  case Reset, History

enum Effect:
  case Ref(ref: VarRef)

  /** `reset(M)` or `history(M)` */
  case Transition(kind: TransitionKind, mode: String)

/** Handler for late or tardy messages, after the reaction body. */
enum Lateness:
  /** `STP(value) {= =}`, or `STAA(...)` when `staa`. */
  case Stp(staa: Boolean, value: Expr, code: Code)
  case Tardy(code: Option[Code])

final case class Deadline(delay: Expr, code: Option[Code])

/** `variable`, `container.variable`, `interleaved(...)`, each with an optional `as alias`. */
final case class VarRef(
    container: Option[String],
    variable: String,
    interleaved: Boolean,
    alias: Option[String]
)(val pos: Pos = Pos.none)

// ---------------------------------------------------------------- expressions and types

/** Literal, verbatim as written. */
enum Literal:
  /** `"..."` or `"""..."""`, with quotes. */
  case Str(raw: String)

  /** `'c'`, with quotes. */
  case Char(raw: String)
  case Int(value: BigInt)

  /** `1.5`, `-.5`, `1.5e3`, verbatim. */
  case Float(raw: String)

  /** `true`, `True`, `false` or `False`. */
  case Bool(raw: String)

object Literal:
  extension (b: Literal.Bool) def value: Boolean = b.raw.equalsIgnoreCase("true")

enum Time:
  case Interval(value: Long, unit: String)
  case Forever, Never

enum Expr:
  case Lit(literal: Literal)
  case TimeExpr(time: Time)
  case ParamRef(name: String)
  case CodeExpr(code: Code)
  case Braced(items: List[Expr])
  case Bracket(items: List[Expr])
  case Paren(items: List[Expr])

enum Initializer:
  /** `= expr` */
  case Assign(expr: Expr)

  /** `{a, b}` (C++) */
  case Braced(items: List[Expr])

  /** `(a, b)` (C++) */
  case Paren(items: List[Expr])

enum Type:
  case TimeType

  /** `name` may contain `.` and `::`; `stars` counts `*`; `array` is a C array suffix. */
  case Named(name: String, args: List[Type], stars: Int, array: Option[ArraySpec])
  case CodeType(code: Code)

/** C-style array suffix: `[]` (length `None`) or `[n]`. */
final case class ArraySpec(length: Option[Int])

enum WidthSpec:
  /** `[]` */
  case Variable

  /** `[t1 + t2 + ...]` */
  case Terms(terms: List[WidthTerm])

enum WidthTerm:
  case Width(value: Int)
  case Param(name: String)
  case WidthOf(ref: VarRef)
  case CodeTerm(code: Code)
