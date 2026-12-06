# LFValidator: checkExpressionIsTime (missing time unit, bare zero)

> Source: https://github.com/lf-lang/lingua-franca/blob/f98cfbed83cb1b994aaadc414884198110c1b34a/core/src/main/java/org/lflang/validation/LFValidator.java (lines 2013-2067)
> Collected: 2026-12-06
> Published: 2026-11-25 (commit date)

Excerpt only: a time-typed expression may be a time literal, a time parameter, or the literal `0`;
another integer literal is an error "Missing time unit.".

```java
  /**
   * Check that the initializer is compatible with the type. Note that if the type is inferred it
   * will necessarily be compatible so this method is not harmful.
   */
  public void typeCheck(Initializer init, InferredType type, EStructuralFeature feature) {
    if (init == null) {
      return;
    }

    if (type.isTime) {
      checkExpressionIsTime(init.getExpr(), feature);
    }
  }

  private void checkExpressionIsTime(Expression value, EStructuralFeature feature) {
    if (value == null || value instanceof Time) {
      return;
    }

    if (value instanceof ParameterReference) {
      if (!ASTUtils.isOfTimeType(((ParameterReference) value).getParameter())
          && target.requiresTypes) {
        error("Referenced parameter is not of time type.", feature);
      }
      return;
    } else if (value instanceof Literal) {
      if (ASTUtils.isZero(((Literal) value).getLiteral())) {
        return;
      }
      if (ASTUtils.isInteger(((Literal) value).getLiteral())) {
        error("Missing time unit.", feature);
        return;
      }
    } else if (target == Target.CPP) {
      if (value instanceof ParenthesisListExpression) {
        final var exprs = ((ParenthesisListExpression) value).getItems();
        if (exprs.size() == 1) {
          checkExpressionIsTime(exprs.get(0), feature);
          return;
        }
      } else if (value instanceof BracedListExpression) {
        final var exprs = ((BracedListExpression) value).getItems();
        if (exprs.size() == 1) {
          checkExpressionIsTime(exprs.get(0), feature);
          return;
        }
      } else if (value instanceof CodeExpr) {
        // We leave checking of target code expressions to the target compiler
        return;
      }
    }

    // fallthrough
    error("Invalid time value.", feature);
  }
```
