package reactors.lf.zioblocks

import reactors.lf

// The shared parser and formatter suites, run with the hand-written parser.

class ParserSuite extends lf.ParserSuite:
  def parser = Parser
class FormatterSuite extends lf.FormatterSuite:
  def parser = Parser
class CorpusSuite extends lf.CorpusSuite:
  def parser = Parser
class ParserPropertySuite extends lf.ParserPropertySuite:
  def parser = Parser
class ParserFuzzSuite extends lf.ParserFuzzSuite:
  def parser = Parser
