# SeLang — Chapter 10: Functions

> **Future me:** This is the chapter where the Java tree-walk interpreter stopped being just a calculator with variables and control flow and gained first-class functions, recursion, return values and closures. Read the quick refresher first, then revisit the relevant section if the code looks unfamiliar.

Based on Robert Nystrom's *Crafting Interpreters*, Chapter 10 (§10.1–10.6; PDF pages 245–280 in the supplied edition). Names below follow jlox; adapt them to SeLang if renamed. This describes the intended end-of-chapter implementation, not a verified snapshot of the repository.

## 1. The 90-second refresher

| Section | What changed | Why |
|---|---|---|
| 10.1 Function calls | `Expr.Call`, `call()`, `finishCall()`, `visitCallExpr()`, `LoxCallable` | Recognize and invoke callable values. |
| 10.2 Native functions | `globals`, native `clock()` | Expose Java functionality to Lox code. |
| 10.3 Function declarations | `Stmt.Function`, `function(kind)` | Parse user-defined functions, parameters and bodies. |
| 10.4 Function objects | `LoxFunction`, `visitFunctionStmt()`, parameter binding | Store executable functions and run their bodies in fresh local scopes. |
| 10.5 Return statements | `Stmt.Return`, `Return` exception, catch in `LoxFunction.call()` | Exit a function from arbitrarily nested statements and deliver a value. |
| 10.6 Closures | Capture declaration environment in `LoxFunction` | Keep surrounding variables accessible even after the outer function exits. |

### The three objects I must not confuse

| Object | Meaning | Contents |
|---|---|---|
| `Stmt.Function` | Declaration syntax (AST) | Name token, parameter tokens, body statements |
| `Expr.Call` | Invocation syntax (AST) | Callee expression, closing parenthesis token, argument expressions |
| `LoxFunction` | Runtime callable value | Declaration AST + captured environment |

`Expr` describes computation; `Object` is the runtime result of computation. `Stmt` describes an action. The interpreter implements `Expr.Visitor<Object>` and `Stmt.Visitor<Void>`.

### Entire execution pipeline

```text
fun add(a,b) { return a+b; }       add(10+5,20)
          |                               |
          v                               v
    Stmt.Function                     Expr.Call
          |                               |
    visitFunctionStmt()             visitCallExpr()
          |                               |
    LoxFunction stored in env ----> evaluate callee
                                          |
                                    evaluate arguments
                                    [15.0, 20.0]
                                          |
                                    validate type + arity
                                          |
                                    LoxFunction.call()
                                          |
                                    new local environment
                                    a=15.0, b=20.0
                                          |
                                    executeBlock(body, env)
                                          |
                                    throw Return(35.0)
                                          |
                                    restore previous scope
                                    catch Return in call()
                                          |
                                    result: 35.0
```

## 2. §10.1 — Function calls

### Grammar: before vs. after

Before Chapter 10, the expression hierarchy was:

```ebnf
expression  → assignment ;
assignment  → IDENTIFIER "=" assignment | logic_or ;
logic_or    → logic_and ( "or" logic_and )* ;
logic_and   → equality ( "and" equality )* ;
equality    → comparison ( ( "!=" | "==" ) comparison )* ;
comparison  → term ( ( ">" | ">=" | "<" | "<=" ) term )* ;
term        → factor ( ( "-" | "+" ) factor )* ;
factor      → unary ( ( "/" | "*" ) unary )* ;
unary       → ( "!" | "-" ) unary | primary ;
primary     → NUMBER | STRING | "true" | "false" | "nil"
            | "(" expression ")" | IDENTIFIER ;
```

Only these expression rules change or are added:

```diff
- unary     → ( "!" | "-" ) unary | primary ;
+ unary     → ( "!" | "-" ) unary | call ;
+ call      → primary ( "(" arguments? ")" )* ;
+ arguments → expression ( "," expression )* ;
```

From lowest to highest binding strength: assignment → or → and → equality → comparison → term → factor → unary → call → primary (atomic/grouped expression). `arguments` is a supporting rule, not another precedence level.

**Why is a function call so close to primary?** Precedence is about binding, not complexity. A function declaration can contain a huge block, but a call is an expression. `-foo(5) * 2` must parse as `(-(foo(5))) * 2`, not `(-foo)(5) * 2`. The call behaves like a postfix operator. Parenthesized primary expressions can also contain arbitrarily complex expressions.

`?` means optional; `*` means zero or more. `foo`, `foo()`, `foo(1,2)` and `foo()(2)` all fit the rule. A callee is an expression, not necessarily a name; the result of one call may itself be callable. Chained calls support patterns such as currying when functions return functions.

### AST and parser

Add to `GenerateAst` (expression types):

```java
"Call : Expr callee, Token paren, List<Expr> arguments"
```

- `callee`: AST of what to invoke, e.g. `Variable(add)` or another `Call`.
- `paren`: **closing** parenthesis token, retained for runtime error locations.
- `arguments`: AST expressions, not evaluated values.
- Generated `accept(visitor)` dispatches to `visitCallExpr(this)`.

Change the fallback in `unary()` from `primary()` to `call()`. The following is the chapter's parser pattern, with the 255-argument check included:

```java
private Expr call() {
    Expr expr = primary();
    while (true) {
        if (match(LEFT_PAREN)) {
            expr = finishCall(expr);
        } else {
            break;
        }
    }
    return expr;
}

private Expr finishCall(Expr callee) {
    List<Expr> arguments = new ArrayList<>();
    if (!check(RIGHT_PAREN)) {
        do {
            if (arguments.size() >= 255) {
                error(peek(), "Can't have more than 255 arguments.");
            }
            arguments.add(expression());
        } while (match(COMMA));
    }
    Token paren = consume(RIGHT_PAREN, "Expect ')' after arguments.");
    return new Expr.Call(callee, paren, arguments);
}
```

**What `finishCall()` actually does:** by entry, the callee and opening `(` are already consumed. Start an empty list. Check for `)` without consuming it (zero arguments). Otherwise parse at least one complete expression; consume a comma if present and repeat. Finally consume `)` and build the AST. Nothing executes here.

| Helper | Behaviour |
|---|---|
| `check(T)` | Inspect next token without consuming it. |
| `match(T)` | Consume if it matches; return boolean. |
| `consume(T, message)` | Require and consume token, or throw a parse error. |

Example `add(10, 20+30);`: `primary()` consumes `add`; `match` consumes `(`; first expression stops at comma; second expression consumes `20+30`; `consume` takes `)`; semicolon is left for statement parsing. Result: `Call(Variable(add), closingParen, [Literal(10), Binary(20,+,30)])`.

For `foo(1)(2)`, the first call becomes the callee of the second: `Call(Call(Variable(foo), [1]), [2])` (parenthesis tokens omitted). This is why we assign `expr = finishCall(expr)` instead of returning immediately. The `while(true)` structure also leaves room for property access in Chapter 12.

The 255 limit is a design choice to keep jlox compatible with the later bytecode interpreter. Report the error without throwing: the parser still knows where it is, so panic-mode recovery is unnecessary. Exactly 255 arguments are allowed.

### Interpreter: what `evaluate()` actually means

```java
private Object evaluate(Expr expr) {
    return expr.accept(this);
}
```

It is the universal entry point for evaluating an expression AST. The Visitor pattern dispatches to the appropriate method. `evaluate(Binary(10,+,20))` visits the binary node, recursively evaluates its children and returns `30.0`. `evaluate(Variable(x))` looks up x. `evaluate(Call(...))` invokes a function and returns its result. Evaluation may also have side effects (assignment or a function that prints).

`LoxCallable` is the shared contract for callable runtime objects:

```java
interface LoxCallable {
    int arity();
    Object call(Interpreter interpreter, List<Object> arguments);
}
```

`arity()` is the required number of arguments. Native functions, user functions and eventually classes implement this interface. The interpreter does not need to know their concrete implementation.

End-of-10.1 visitor:

```java
@Override
public Object visitCallExpr(Expr.Call expr) {
    Object callee = evaluate(expr.callee);
    List<Object> arguments = new ArrayList<>();
    for (Expr argument : expr.arguments) {
        arguments.add(evaluate(argument));
    }
    if (!(callee instanceof LoxCallable)) {
        throw new RuntimeError(expr.paren, "Can only call functions and classes.");
    }
    LoxCallable function = (LoxCallable) callee;
    if (arguments.size() != function.arity()) {
        throw new RuntimeError(expr.paren,
            "Expected " + function.arity() + " arguments but got "
            + arguments.size() + ".");
    }
    return function.call(this, arguments);
}
```

For `add(10+5,20*2)`, evaluate callee to obtain the function object, evaluate arguments left-to-right to `[15.0,40.0]`, validate callable type and arity, then invoke it. `this` is the Interpreter instance. The function's returned value becomes the value of the call expression.

**Important:** the parser uses `List<Expr>`; the interpreter uses `List<Object>`. Type and arity checks happen at runtime, after argument evaluation. `var x = 10; x();` is valid syntax but an invalid call. Centralized validation avoids duplicating checks in every callable class.

## 3. §10.2 — Native functions

Native means implemented in the host language (Java) and exposed to the guest language (Lox/SeLang). It does not mean a JNI native method here. The chapter adds `clock()` for benchmarking scripts without including JVM startup overhead in the measurement.

```java
final Environment globals = new Environment();
private Environment environment = globals;

Interpreter() {
    globals.define("clock", new LoxCallable() {
        @Override
        public int arity() { return 0; }

        @Override
        public Object call(Interpreter interpreter, List<Object> arguments) {
            return (double) System.currentTimeMillis() / 1000.0;
        }

        @Override
        public String toString() { return "<native fn>"; }
    });
}
```

`globals` is a fixed reference to the outermost environment. `environment` changes as execution enters and leaves scopes. The anonymous Java class implements the same callable interface as later user-defined functions. `clock()` returns wall-clock seconds since the Unix epoch in this implementation; subtract calls to estimate elapsed time.

```lox
var start = clock();
var i = 0;
while (i < 10000) { i = i + 1; }
print clock() - start;
```

Lox functions and variables share a namespace (Lisp-1): a function is a value and can be assigned to a variable. The book keeps `print` as a statement for compatibility. A future SeLang standard library could expose `sqrt`, `input`, file APIs, etc.; these are optional extensions, not implemented by this chapter. An FFI lets users provide their own native bindings; jlox does not implement one here.

## 4. §10.3 — Function declarations

A declaration creates a function and binds a name; it does not call it. Function declarations are permitted wherever declarations are allowed (top level and inside blocks), not everywhere a bare statement is expected.

```ebnf
declaration → funDecl | varDecl | statement ;
funDecl     → "fun" function ;
function    → IDENTIFIER "(" parameters? ")" block ;
parameters  → IDENTIFIER ( "," IDENTIFIER )* ;
```

Add statement AST type:

```java
"Function : Token name, List<Token> params, List<Stmt> body"
```

In `declaration()`, inside the existing try/catch, add `if (match(FUN)) return function("function");` before other declaration alternatives.

```java
private Stmt.Function function(String kind) {
    Token name = consume(IDENTIFIER, "Expect " + kind + " name.");
    consume(LEFT_PAREN, "Expect '(' after " + kind + " name.");
    List<Token> parameters = new ArrayList<>();
    if (!check(RIGHT_PAREN)) {
        do {
            if (parameters.size() >= 255) {
                error(peek(), "Can't have more than 255 parameters.");
            }
            parameters.add(consume(IDENTIFIER, "Expect parameter name."));
        } while (match(COMMA));
    }
    consume(RIGHT_PAREN, "Expect ')' after parameters.");
    consume(LEFT_BRACE, "Expect '{' before " + kind + " body.");
    List<Stmt> body = block();
    return new Stmt.Function(name, parameters, body);
}
```

Parameters are **identifier tokens**; arguments are **expressions** at parse time and **values** at runtime. The opening `{` is consumed before calling `block()` (which expects it already consumed). `kind` allows reusing this method to parse class methods later, with better diagnostics. The body is `List<Stmt>`, not raw source and not a separate `Stmt.Block`.

## 5. §10.4 — Function objects

`Stmt.Function` describes syntax; `LoxFunction` implements runtime behaviour. Keep the two separate. At this point (before closures), `LoxFunction` stores the declaration and takes it in its constructor. `arity()` returns `declaration.params.size()`; `toString()` returns a readable `<fn name>` representation.

Declaration visitor before §10.6:

```java
@Override
public Void visitFunctionStmt(Stmt.Function stmt) {
    LoxFunction function = new LoxFunction(stmt);
    environment.define(stmt.name.lexeme, function);
    return null;
}
```

This stores a callable object without running its body. `var alias = add; alias(10,20);` works because the function is a first-class value.

Original §10.4 call implementation:

```java
@Override
public Object call(Interpreter interpreter, List<Object> arguments) {
    Environment environment = new Environment(interpreter.globals);
    for (int i = 0; i < declaration.params.size(); i++) {
        environment.define(declaration.params.get(i).lexeme, arguments.get(i));
    }
    interpreter.executeBlock(declaration.body, environment);
    return null;
}
```

1. Create a fresh local environment for this invocation (initially parented to globals).
2. Bind each parameter name to the corresponding already-evaluated argument value. Arity has already been checked.
3. Run the body in that environment.
4. Return Java `null` (Lox `nil`) until explicit returns are implemented.

For `fun add(a,b) { print a+b; } add(10,20);`, the function object holds the declaration while the invocation environment holds `a=10.0, b=20.0`. A second call uses the same function object but creates a different environment. Recursive calls need independent local bindings too, otherwise they overwrite each other's parameters.

### `executeBlock()` already exists! (Chapter 8)

```java
void executeBlock(List<Stmt> statements, Environment environment) {
    Environment previous = this.environment;
    try {
        this.environment = environment;
        for (Stmt statement : statements) execute(statement);
    } finally {
        this.environment = previous;
    }
}
```

This temporarily changes the interpreter's active environment, executes each statement, and restores the caller's environment even if an exception occurs. It reuses the machinery originally written for ordinary braced blocks. It must be accessible to `LoxFunction` (not private in the book). Function parameters and the body's top-level local variables live in the same environment, with nested blocks getting their own scopes.

**Do not confuse `visitCallExpr()` and `LoxFunction.call()`:** the former evaluates the callee and arguments and validates the invocation; the latter binds parameters and executes the user-defined body.

## 6. §10.5 — Return statements

A function body consists of statements, which do not yield expression values. We need an explicit way to exit the body and send a value back to the caller.

```ebnf
statement  → exprStmt | forStmt | ifStmt | printStmt
           | returnStmt | whileStmt | block ;
returnStmt → "return" expression? ";" ;
```

Add the statement AST type:

```java
"Return : Token keyword, Expr value"
```

In `statement()`, dispatch with `if (match(RETURN)) return returnStatement();`.

```java
private Stmt returnStatement() {
    Token keyword = previous();
    Expr value = null;
    if (!check(SEMICOLON)) value = expression();
    consume(SEMICOLON, "Expect ';' after return value.");
    return new Stmt.Return(keyword, value);
}
```

`return;` has no expression AST; `return nil;` has a literal expression whose evaluated value is null. Both return Lox `nil`. Reaching the end of a function also returns `nil`.

### Why the hell did we use a Java exception?

```lox
fun test() {
    while (true) {
        if (true) return 42;
        print "unreachable";
    }
    print "also unreachable";
}
print test(); // 42
```

The Lox `return` must escape the entire current Lox function, not merely the Java visitor that is executing the return statement. Our recursive tree-walk interpreter uses Java's call stack to walk the AST. A normal Java `return` in `visitReturnStmt()` would exit only that Java method; the containing loop could continue. Also, statement visitors return `Void`, not expression values.

We could propagate a special result through every statement visitor, but that complicates all blocks, loops and conditionals. Instead, use Java's exception unwinding to jump to the nearest function invocation's catch block.

```text
visitReturnStmt()       throw Return(42.0)
    | unwind
visitIfStmt()
    | unwind
executeBlock()          finally: restore previous environment
    | unwind
visitBlockStmt()
    | unwind
visitWhileStmt()
    | unwind
executeBlock()          finally: restore caller environment
    | unwind
LoxFunction.call()      catch Return, extract 42.0
    | normal Java return
visitCallExpr()         receives 42.0
```

This stack is schematic: intermediate `execute()` and visitor dispatch frames are omitted. The exception represents **normal Lox control flow**, not a runtime error.

### Implementation

New `Return.java`:

```java
class Return extends RuntimeException {
    final Object value;

    Return(Object value) {
        super(null, null, false, false);
        this.value = value;
    }
}
```

The superclass arguments are message, cause, enableSuppression and writableStackTrace. We need no diagnostic message, cause, suppressed exceptions or recorded stack trace for a normal return. Disabling stack-trace generation avoids unnecessary overhead. `RuntimeException` is unchecked, so we do not need `throws` declarations throughout the visitor machinery.

In `Interpreter.java`:

```java
@Override
public Void visitReturnStmt(Stmt.Return stmt) {
    Object value = null;
    if (stmt.value != null) value = evaluate(stmt.value);
    throw new Return(value);
}
```

In `LoxFunction.call()`, replace the plain `executeBlock()` call with:

```java
try {
    interpreter.executeBlock(declaration.body, environment);
} catch (Return returnValue) {
    return returnValue.value;
}
return null;
```

**Crucial:** `executeBlock()` uses `finally` to restore the previous environment, including while a `Return` exception is unwinding. Otherwise the interpreter could remain stuck in the function's scope. Each recursive invocation has its own catch, so a return exits only the nearest active function, not every function on the stack. Catch `Return` specifically; don't swallow actual runtime errors.

Test recursion and returns together:

```lox
fun factorial(n) {
    if (n <= 1) return 1;
    return n * factorial(n - 1);
}
print factorial(5); // 120
```

The book also uses recursive Fibonacci as a benchmark exercising most of the features built so far. The chapter's implementation still needs Chapter 11 to reject a top-level `return` properly.

## 7. §10.6 — Local functions and closures

### The page 275 example that initially made no sense

```lox
fun makeCounter() {
    var i = 0;
    fun count() {
        i = i + 1;
        print i;
    }
    return count;
}
var counter = makeCounter();
counter(); // 1 (after fix)
counter(); // 2 (after fix)
```

Why does this fail before closures?

1. Declaring `makeCounter` registers a function object in globals.
2. Calling it creates an environment containing `i = 0` and `count`.
3. `return count` returns the function **object**, not the result of calling it. The object only stores `Stmt.Function` at this stage.
4. `executeBlock()` restores the caller's environment. The returned function is stored globally under `counter`; the outer invocation environment is no longer reachable through it.
5. Calling `counter()` creates a new local environment with `globals` as parent, because the original `call()` hard-codes `new Environment(interpreter.globals)`.
6. Evaluating `i + 1` searches the inner call's environment, then globals. Neither contains `i`, so an undefined-variable runtime error occurs.

```text
BEFORE (broken lookup)                  AFTER (correct lookup)
count call environment                  count call environment
    | enclosing                             | enclosing
    v                                       v
globals                                 makeCounter environment
                                            i = 0
makeCounter environment                     count = function
    i = 0                                   | enclosing
    (not in lookup chain)                   v
                                        globals
```

The failure is not because the parser forgot the code of `count`. It remembers its body perfectly. The problem is that the function cannot access the environment that contains its nonlocal variable. Even calling `count()` before `makeCounter()` exits would fail to find `i` with the old hard-coded global parent (assuming no global `i`).

### The fix: capture the declaration environment

A closure pairs executable code with the lexical environment surrounding its declaration. In jlox, retain a reference to the entire environment rather than copying individual values.

```diff
  private final Stmt.Function declaration;
+ private final Environment closure;

- LoxFunction(Stmt.Function declaration) {
+ LoxFunction(Stmt.Function declaration, Environment closure) {
      this.declaration = declaration;
+     this.closure = closure;
  }
```

Capture the current environment at **declaration time** in `visitFunctionStmt()`:

```java
@Override
public Void visitFunctionStmt(Stmt.Function stmt) {
    LoxFunction function = new LoxFunction(stmt, environment);
    environment.define(stmt.name.lexeme, function);
    return null;
}
```

Use the captured environment as the enclosing scope at **invocation time**:

```diff
- Environment environment = new Environment(interpreter.globals);
+ Environment environment = new Environment(closure);
```

Do not use the caller's current environment instead: the lexical scope depends on where the function was declared, not where it is invoked.

### Why does `i` persist?

```text
Global environment
  counter ──> LoxFunction(count)
                   | declaration: AST of count
                   | closure reference
                   v
             makeCounter invocation environment
                 i = 0 (then 1, then 2)
                 count = LoxFunction(count)
                 enclosing ──> globals
```

`counter()` creates a fresh invocation environment each time, but the same captured outer environment is its parent. Assignment finds and updates the existing `i` binding there. Java keeps the captured environment alive while reachable, even though the original `makeCounter()` call has finished. The reference is not a snapshot of `i`.

| Invocation | Previous i | Updated i | Output |
|---|---:|---:|---:|
| First `counter()` | 0 | 1 | 1 |
| Second `counter()` | 1 | 2 | 2 |
| Third `counter()` | 2 | 3 | 3 |

Two calls to `makeCounter()` create two different outer environments, so their counters maintain independent state. Two variables referencing the same returned function share its captured state.

### Final `LoxFunction.java` at the end of Chapter 10

Package declaration omitted; keep the package used by the project.

```java
import java.util.List;

class LoxFunction implements LoxCallable {
    private final Stmt.Function declaration;
    private final Environment closure;

    LoxFunction(Stmt.Function declaration, Environment closure) {
        this.declaration = declaration;
        this.closure = closure;
    }

    @Override
    public int arity() {
        return declaration.params.size();
    }

    @Override
    public Object call(Interpreter interpreter, List<Object> arguments) {
        Environment environment = new Environment(closure);
        for (int i = 0; i < declaration.params.size(); i++) {
            environment.define(declaration.params.get(i).lexeme, arguments.get(i));
        }
        try {
            interpreter.executeBlock(declaration.body, environment);
        } catch (Return returnValue) {
            return returnValue.value;
        }
        return null;
    }

    @Override
    public String toString() {
        return "<fn " + declaration.name.lexeme + ">";
    }
}
```

## 8. Files changed — where to look in the repository

| File | What to find |
|---|---|
| `GenerateAst.java` | `Call`, `Function`, `Return` node specifications |
| `Expr.java` | Generated `Expr.Call` and visitor method |
| `Stmt.java` | Generated `Stmt.Function`, `Stmt.Return` and visitor methods |
| `Parser.java` | `unary`, `call`, `finishCall`, `function`, `returnStatement`; declaration/statement dispatch |
| `Interpreter.java` | `globals`, native registration, `visitCallExpr`, `visitFunctionStmt`, `visitReturnStmt` |
| `LoxCallable.java` | New common callable interface |
| `LoxFunction.java` | New runtime function representation, arity, parameter binding, execution, returns, closure |
| `Return.java` | New control-flow exception |
| `Environment.java` | Existing enclosing-chain lookup/assignment reused for closures |
| `Scanner.java` / `TokenType.java` | Existing `FUN`, `RETURN`, comma and parentheses tokens; no new scanner rules needed if following the book |

## 9. Regression tests — run these when returning to the project

Each program is intended as a separate run unless stated otherwise. These are expected results for the book's implementation; I have not executed them against the SeLang repository.

### Basic calls, first-class functions and implicit returns

```lox
fun add(a, b) { return a + b; }
print add(10 + 5, 20 * 2); // 55
var alias = add;
print alias(1, 2); // 3
print add; // <fn add>
fun nothing() {}
print nothing(); // nil
fun bare() { return; }
print bare(); // nil
```

### Independent closures and chained calls

```lox
fun makeCounter() {
    var i = 0;
    fun count() {
        i = i + 1;
        return i;
    }
    return count;
}
var a = makeCounter();
var b = makeCounter();
print a(); // 1
print a(); // 2
print b(); // 1
print makeCounter()(); // 1
var alias = a;
print alias(); // 3
```

### Lexical scope rather than caller scope

```lox
var x = "global";
fun read() { print x; }
{
    var x = "caller local";
    read(); // global
}
```

### Failure cases (run separately)

| Program | Expected behaviour |
|---|---|
| `var x = 10; x();` | Runtime error: not callable |
| `clock(1);` | Runtime arity error |
| `fun f(a) {} f();` | Runtime arity error |
| `clock(;` | Parse error |
| `clock(1,);` | Parse error; trailing comma not supported |
| Call or declaration with 256 arguments/parameters | Parse-time error, without immediate panic-mode unwinding |

Also run the factorial and early-return examples in §10.5. Check that `print clock();` produces a numeric value.

## 10. Where to resume: Chapter 11 — Resolving and Binding

Closures work for counters, but the book explicitly warns that a subtle scoping bug remains. The environment is mutable: a declaration added later to the captured scope can incorrectly change which variable a function reads.

Preview of the issue to investigate next (not fixed in Chapter 10):

```lox
var a = "global";
{
    fun showA() { print a; }
    showA();
    var a = "block";
    showA();
}
```

Lexical resolution should make both calls print `global`. At this stage the second call can instead print `block`. Chapter 11 adds static resolution so variable expressions refer to the correct lexical declaration. It also handles errors such as returning from top-level code.

### Optional book challenges (not required for the core implementation)

- Investigate how Smalltalk avoids the per-call arity check.
- Add anonymous function expressions (lambdas), including the ambiguity with named function declarations at the start of a statement.
- Investigate whether parameters and local declarations share a scope, including redeclaring a parameter name. In Chapter 10 they share an environment; Chapter 11 adds additional declaration checks.

## Final mental model

**Declaration:** parse code → wrap AST into function object → capture scope → bind name.

**Invocation:** evaluate callee → evaluate arguments → validate → create fresh local scope parented to closure → bind parameters → execute body → catch return (if any) → restore caller scope → yield result.

The important insight is that most of Chapter 10 reuses earlier work: expression parsing, the Visitor pattern, environments, local variable binding, block execution and Java's stack unwinding. The new functionality comes from combining these pieces, not rebuilding the interpreter.

**Source:** Robert Nystrom, *Crafting Interpreters*, Chapter 10, [Functions](https://craftinginterpreters.com/functions.html). Code snippets follow the book's Java naming and implementation; explanatory traces, regression tests and SeLang notes are included as study aids. Chapter 11 preview is labeled separately.
