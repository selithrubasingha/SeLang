# Chapter 7 — Evaluating Expressions
> SeLang / Crafting Interpreters revision notes | Book §7.1–7.4, PDF pp. 157–179

## 1. Where we are in the interpreter

```text
Source code → Scanner → Tokens → Parser → AST → Interpreter → Runtime value
```
Chapters 4–6 build the front end. Chapter 7 walks the AST and actually executes expressions.
This is a **tree-walk interpreter**: no bytecode or machine-code generation yet.
Example: `2 + 3 * 4` becomes `Binary(2, +, Binary(3, *, 4))` and evaluates to 14.
The parser determines precedence and associativity; the interpreter follows the resulting tree.

## 2. Runtime values (§7.1)
Lox is dynamically typed, Java is statically typed. Use Java `Object` to represent any Lox value.

| Lox type | Java representation |
|---|---|
| Number | `Double` (boxed `double`) |
| String | `String` |
| Boolean | `Boolean` |
| nil | `null` |
| Any value | `Object` |

- `instanceof` checks the actual Java runtime type before casting.
- Java handles object representation, allocation and garbage collection for jlox.
- A **literal** is syntax in source code; a **value** is the result of evaluating syntax. `2 + 3` produces a value 5 without a literal 5 in the source.

## 3. Visitor pattern refresher (important!)
The AST stores structure, not interpreter logic. Visitor separates operations from AST node classes.
`GenerateAst.java` creates `Expr.java`, its nested classes, Visitor interface and accept methods.

```java
abstract class Expr {
    interface Visitor<R> {
        R visitBinaryExpr(Binary expr);
        R visitGroupingExpr(Grouping expr);
        R visitLiteralExpr(Literal expr);
        R visitUnaryExpr(Unary expr);
    }
    abstract <R> R accept(Visitor<R> visitor);
    // Other node types omitted.
}
```
Each concrete node overrides `accept()`; e.g. inside `Expr.Binary`:
```java
@Override
<R> R accept(Visitor<R> visitor) {
    return visitor.visitBinaryExpr(this);
}
```

### What is `<R>`?
In `<R> R accept(Visitor<R> visitor)`, the first `<R>` declares a method-level generic type parameter, the second `R` is the return type, and `Visitor<R>` is the parameter type. Java infers R from the supplied visitor.

| Visitor implementation | R | Result |
|---|---|---|
| `AstPrinter implements Expr.Visitor<String>` | String | AST text |
| `Interpreter implements Expr.Visitor<Object>` | Object | Runtime value |
| Chapter 8: `Stmt.Visitor<Void>` | Void | No meaningful result; return null |

The same AST can be processed by different visitors without changing the AST classes.
`accept()` chooses the correct visitor method based on the concrete AST node (double dispatch).

```java
class Interpreter implements Expr.Visitor<Object> {
    private Object evaluate(Expr expr) {
        return expr.accept(this);
    }
    // Implement each visit method here.
}
```
`this` is the Interpreter object. The expression's `accept()` calls back into its matching visit method.

## 4. Evaluating expressions (§7.2)

### Literals and grouping
```java
@Override
public Object visitLiteralExpr(Expr.Literal expr) {
    return expr.value;
}
@Override
public Object visitGroupingExpr(Expr.Grouping expr) {
    return evaluate(expr.expression);
}
```
The scanner already produced literal values; the parser placed them in AST nodes. Evaluation simply retrieves them.
Grouping recursively evaluates its child. Keep the grouping node: Chapter 8 uses it to reject `(a) = 3`.

### Unary operators and truthiness
```java
@Override
public Object visitUnaryExpr(Expr.Unary expr) {
    Object right = evaluate(expr.right);
    switch (expr.operator.type) {
        case BANG: return !isTruthy(right);
        case MINUS:
            checkNumberOperand(expr.operator, right);
            return -(double) right;
    }
    return null; // Unreachable for valid unary ASTs.
}
private boolean isTruthy(Object object) {
    if (object == null) return false;
    if (object instanceof Boolean) return (boolean) object;
    return true;
}
```
Only `false` and `nil` are falsey. **Unlike Python, 0 and the empty string are truthy.**
`!nil` → true; `!0` → false; `-"hello"` → runtime error.

### Binary operators
Evaluate left operand, then right operand, then perform the operation (post-order traversal).
```java
@Override
public Object visitBinaryExpr(Expr.Binary expr) {
    Object left = evaluate(expr.left);
    Object right = evaluate(expr.right);
    switch (expr.operator.type) {
        case MINUS:
            checkNumberOperands(expr.operator, left, right);
            return (double) left - (double) right;
        case PLUS:
            if (left instanceof Double && right instanceof Double)
                return (double) left + (double) right;
            if (left instanceof String && right instanceof String)
                return (String) left + (String) right;
            throw new RuntimeError(expr.operator,
                "Operands must be two numbers or two strings.");
        case SLASH:
            checkNumberOperands(expr.operator, left, right);
            return (double) left / (double) right;
        case STAR:
            checkNumberOperands(expr.operator, left, right);
            return (double) left * (double) right;
        case GREATER:
            checkNumberOperands(expr.operator, left, right);
            return (double) left > (double) right;
        case GREATER_EQUAL:
            checkNumberOperands(expr.operator, left, right);
            return (double) left >= (double) right;
        case LESS:
            checkNumberOperands(expr.operator, left, right);
            return (double) left < (double) right;
        case LESS_EQUAL:
            checkNumberOperands(expr.operator, left, right);
            return (double) left <= (double) right;
        case BANG_EQUAL: return !isEqual(left, right);
        case EQUAL_EQUAL: return isEqual(left, right);
    }
    return null; // Unreachable.
}
private boolean isEqual(Object a, Object b) {
    if (a == null && b == null) return true;
    if (a == null) return false;
    return a.equals(b);
}
```
- `+` is overloaded: two numbers add, two strings concatenate; mixed types fail.
- `==` and `!=` do not coerce types. `1 == "1"` is false. Handle null before calling `.equals()`.
- Boxed `Double.equals()` differs from primitive IEEE comparisons for NaN (and signed zero). In this implementation `(0 / 0) == (0 / 0)` is true.
- Default division follows Java double behavior (infinity/NaN); rejecting division by zero is a book challenge, not base behavior.
- Left-to-right evaluation order matters once expressions have side effects. Both operands are evaluated before the operator's type checks (unless evaluation itself fails).

## 5. Runtime errors (§7.3)
Syntax errors are caught before execution. Runtime errors occur when executing structurally valid code, e.g. `2 * (3 / -"muffin")`.
Do not allow Java's `ClassCastException` to leak to the language user. Check types and throw a language-specific exception.

```java
class RuntimeError extends RuntimeException {
    final Token token;
    RuntimeError(Token token, String message) {
        super(message);
        this.token = token;
    }
}
```
```java
private void checkNumberOperand(Token operator, Object operand) {
    if (operand instanceof Double) return;
    throw new RuntimeError(operator, "Operand must be a number.");
}
private void checkNumberOperands(Token operator, Object left, Object right) {
    if (left instanceof Double && right instanceof Double) return;
    throw new RuntimeError(operator, "Operands must be numbers.");
}
```
The token tells us where the error occurred. Exceptions unwind nested evaluation calls to `interpret()`, rather than returning meaningless values to parent nodes. A REPL can continue after reporting an error.

## 6. Connecting the interpreter (§7.4)
Chapter 7 entry point (replaced in Chapter 8):
```java
void interpret(Expr expression) {
    try {
        Object value = evaluate(expression);
        System.out.println(stringify(value));
    } catch (RuntimeError error) {
        Lox.runtimeError(error);
    }
}
private String stringify(Object object) {
    if (object == null) return "nil";
    if (object instanceof Double) {
        String text = object.toString();
        if (text.endsWith(".0")) text = text.substring(0, text.length() - 2);
        return text;
    }
    return object.toString();
}
```
In `Lox.java` (or SeLang's equivalent driver): keep one static Interpreter instance; scan, parse, return early if `hadError`, then call `interpreter.interpret(expression)`.
`runtimeError()` reports the message and token line, sets `hadRuntimeError`. Script exit codes: 65 for syntax errors, 70 for runtime errors. REPL resets the syntax-error flag after each input.

## 7. Quick sanity tests (Chapter 7 REPL)
Enter expressions without semicolons at this stage.

| Input | Expected |
|---|---|
| `2 + 3 * 4` | 14 |
| `(2 + 3) * 4` | 20 |
| `10 - 5 - 2` | 3 |
| `-(-5)` | 5 |
| `"hello" + " world"` | hello world |
| `!nil` | true |
| `!0` | false |
| `nil == nil` | true |
| `1 == "1"` | false |
| `"hello" + 5` | Runtime error |
| `-"hello"` | Runtime error |

## 8. Files and what to remember later
- `Interpreter.java`: new visitor, evaluation, type checks, stringify and interpret entry point.
- `RuntimeError.java`: exception + source token.
- `Lox.java`: wire interpreter to parser; report runtime errors.
- `Expr.java` / `GenerateAst.java`: existing four expression types remain unchanged during Chapter 7.
- Chapter 8 changes the driver and interpreter to execute lists of statements. Expressions remain evaluated through the same `evaluate()` mechanism.

**Mental model:** AST = structure; Visitor = dispatch; Interpreter = execution; Object = runtime value; RuntimeError = controlled failure.
