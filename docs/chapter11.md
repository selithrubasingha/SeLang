# Chapter 11 — Resolving and Binding

> SeLang / jlox revision notes — based on *Crafting Interpreters*, §§11.1–11.5, and the questions I worked through while implementing the chapter.

## 1. Why did we need a resolver? (11.1–11.2)

Chapter 10 introduced closures. A function captures a reference to the environment in which it was declared. But that environment is mutable: adding a variable later can accidentally change which declaration a function accesses.

```lox
var a = "global";
{
    fun showA() {
        print a;
    }
    showA();
    var a = "block";
    showA();
}
```

- Before Chapter 11: `global`, `block` (bug).
- After Chapter 11: `global`, `global` (correct for Lox).

**Why isn't `global`, `block` correct?** A variable reference must bind to the nearest enclosing declaration that precedes it in the source. The block's `a` appears after the function's `print a`, so it is not eligible. The time at which the function is called does not change this binding.

**My original confusion: does the furthest or closest scope win?** The closest *already encountered* declaration wins. Source order determines eligibility; scope distance determines priority. If `var a = "block";` were placed before the function, the function would print `block`. If we instead reassigned the global `a`, the function would observe its new value.

**A binding stays fixed; its value can change.**

The book considers persistent environments as another solution: each declaration creates a new environment version, leaving previously captured versions unchanged. Instead, jlox keeps mutable environments and resolves bindings in a separate static analysis pass.

```text
Source → Scanner → Tokens → Parser → AST → Resolver → Interpreter
                                             |            ↑
                                             └─ distances ┘
```

The parser checks syntax. The resolver determines meaning (semantic analysis), without evaluating expressions, printing, calling functions or following runtime control flow.

## 2. The three data structures (11.3–11.4)

| Class | Data structure | Purpose |
|---|---|---|
| Resolver | `Stack<Map<String, Boolean>> scopes` | Track local names and their definition status |
| Interpreter | `Map<Expr, Integer> locals` | Remember lexical distance for each variable usage |
| Environment | `Map<String, Object> values` | Store actual runtime values |

A scope is a static concept; an environment is its runtime counterpart. The resolver's stack excludes globals. `false` means declared but not yet defined, `true` means defined, and an absent key means the name is not declared in that particular scope.

## 3. Resolver and the Visitor pattern (11.3.1)

`Resolver implements Expr.Visitor<Void>, Stmt.Visitor<Void>`. It visits AST nodes just like the interpreter, but produces no expression values.

```java
private final Interpreter interpreter;
private final Stack<Map<String, Boolean>> scopes = new Stack<>();

Resolver(Interpreter interpreter) {
    this.interpreter = interpreter;
}

void resolve(List<Stmt> statements) {
    for (Stmt statement : statements) resolve(statement);
}
private void resolve(Stmt stmt) { stmt.accept(this); }
private void resolve(Expr expr) { expr.accept(this); }

private void beginScope() { scopes.push(new HashMap<>()); }
private void endScope() { scopes.pop(); }

@Override
public Void visitBlockStmt(Stmt.Block stmt) {
    beginScope();
    resolve(stmt.statements);
    endScope();
    return null;
}
```

### What exactly happens in `.accept(this)`?

For a binary expression `a + b`, `resolve(expr)` calls `expr.accept(this)` with the Resolver as `this`. Java dispatches to the actual node's `accept()` implementation in `Expr.java`:

```java
// Inside Expr.Binary
@Override
<R> R accept(Visitor<R> visitor) {
    return visitor.visitBinaryExpr(this);
}
```

Here `visitor` is the Resolver and `this` is the Binary node. Control returns to `Resolver.visitBinaryExpr()`, which explicitly resolves its left and right operands. The same AST accepts an Interpreter visitor later, producing values instead.

**Do we visit every token?** No. The parser converts tokens into statement and expression nodes. For `var a = 10 + 20;`, the resolver visits `Stmt.Var`, `Expr.Binary` and two `Expr.Literal` nodes. Punctuation and operators do not get separate visitor calls.

`accept()` only dispatches; it does not automatically visit children. The visitor methods must do that. This is a recursive depth-first traversal. Literals have no children or bindings, so their visitor returns `null`; that ends only the current branch, not the whole traversal.

## 4. Declare → Resolve → Define (11.3.2)

```java
@Override
public Void visitVarStmt(Stmt.Var stmt) {
    declare(stmt.name);
    if (stmt.initializer != null) resolve(stmt.initializer);
    define(stmt.name);
    return null;
}

// Final version, including the duplicate-name check from 11.5.
private void declare(Token name) {
    if (scopes.isEmpty()) return;
    Map<String, Boolean> scope = scopes.peek();
    if (scope.containsKey(name.lexeme)) {
        Lox.error(name, "Already a variable with this name in this scope.");
    }
    scope.put(name.lexeme, false);
}
private void define(Token name) {
    if (scopes.isEmpty()) return;
    scopes.peek().put(name.lexeme, true);
}
```

For `var a = b + 10;` inside a block:

1. `declare(a)` inserts `a → false` in the current scope.
2. `resolve(initializer)` traverses `b + 10` and binds the reference to `b`. It does not calculate the sum.
3. `define(a)` changes the entry to `true`.

Why separate the steps? To reject `var a = a;` inside a local scope, even if an outer `a` exists. The local name shadows the outer name, but is not ready to be read in its own initializer. The next method detects this intermediate `false` state.

## 5. Variable references and assignments (11.3.3–11.3.4)

```java
@Override
public Void visitVariableExpr(Expr.Variable expr) {
    if (!scopes.isEmpty() &&
        scopes.peek().get(expr.name.lexeme) == Boolean.FALSE) {
        Lox.error(expr.name, "Can't read local variable in its own initializer.");
    }
    resolveLocal(expr, expr.name);
    return null;
}

private void resolveLocal(Expr expr, Token name) {
    for (int i = scopes.size() - 1; i >= 0; i--) {
        if (scopes.get(i).containsKey(name.lexeme)) {
            interpreter.resolve(expr, scopes.size() - 1 - i);
            return;
        }
    }
}

@Override
public Void visitAssignExpr(Expr.Assign expr) {
    resolve(expr.value);
    resolveLocal(expr, expr.name);
    return null;
}
```

`resolveLocal()` searches from the top of the scope stack toward the bottom, stopping at the first matching name. Distance = top index − matching index.

```lox
{
    var a = 10;
    {
        var b = 20;
        {
            var c = 30;
            print a + b + c;
        }
    }
}
```

| Stack index | Name | Distance from innermost scope |
|---|---|---|
| 2 (top) | c | 0 |
| 1 | b | 1 |
| 0 | a | 2 |

No matching local? Record nothing; the interpreter will look directly in globals. Global existence is checked at runtime, allowing forward global references where execution order permits them.

**The three confusing `resolve` methods:**

| Method | Job |
|---|---|
| `Resolver.resolve(node)` | Dispatch to the visitor and traverse AST |
| `Resolver.resolveLocal(expr, name)` | Find the declaration and calculate distance |
| `Interpreter.resolve(expr, depth)` | Store that distance in `locals` |

For `a = b + c`, `resolve(expr.value)` traverses the RHS, while `resolveLocal(expr, expr.name)` binds the assignment target. The target name is a token, not a separate variable-expression child in `Expr.Assign`.

## 6. Function declarations (11.3.5)

A function introduces its name in the surrounding scope, then a new scope for its parameters and body.

```java
@Override
public Void visitFunctionStmt(Stmt.Function stmt) {
    declare(stmt.name);
    define(stmt.name);
    resolveFunction(stmt, FunctionType.FUNCTION);
    return null;
}

// Final version, including function-context tracking from 11.5.
private void resolveFunction(Stmt.Function function, FunctionType type) {
    FunctionType enclosingFunction = currentFunction;
    currentFunction = type;
    beginScope();
    for (Token param : function.params) {
        declare(param);
        define(param);
    }
    resolve(function.body);
    endScope();
    currentFunction = enclosingFunction;
}
```

Why define the function name before resolving its body? Recursive references must be able to bind to it, and the body does not execute until the function is called. Parameters are immediately defined because their values will be supplied before the body executes.

```lox
{
    var a = 10;
    fun add(b, c) {
        var result = a + b + c;
        return result;
    }
}
```

While resolving the body, the stack contains the function scope (`b`, `c`, `result`) above the outer block (`a`, `add`). The reference to `a` has distance 1; references to `b`, `c`, `result` have distance 0. Parameters and direct body locals share **one** scope, matching the runtime function environment.

The resolver analyzes the function body even if it is never called. The interpreter creates the function object at declaration and executes its body on each call.

## 7. Remaining AST nodes (11.3.6)

Most visitor methods simply recurse into children and return `null`.

| Node | What to resolve |
|---|---|
| Binary / Logical | `left` and `right` (no short-circuiting) |
| Unary / Grouping | `right` / `expression` |
| Literal | Nothing |
| Call | `callee` and every argument |
| Expression / Print statement | `expression` |
| If | Condition, then branch, optional else branch |
| While | Condition and body once |
| Return | Optional value; validate context in 11.5 |

The resolver has no runtime control flow or side effects. Both branches of an `if` are analyzed, and loops are not repeatedly executed.

## 8. Connecting the resolver to the interpreter (11.4)

Add to `Interpreter.java`:

```java
private final Map<Expr, Integer> locals = new HashMap<>();

void resolve(Expr expr, int depth) {
    locals.put(expr, depth);
}
```

The resolver calls this method during analysis. The map is a **side table**: metadata stored separately from AST nodes. Each AST expression has its own identity, so two references to the same name can have different distances. Do not key the map by variable name.

### 11.4.1 Reading a variable

```java
@Override
public Object visitVariableExpr(Expr.Variable expr) {
    return lookUpVariable(expr.name, expr);
}

private Object lookUpVariable(Token name, Expr expr) {
    Integer distance = locals.get(expr);
    if (distance != null) {
        return environment.getAt(distance, name.lexeme);
    }
    return globals.get(name);
}
```

`Integer` rather than `int` allows `null`, indicating no recorded local binding. A distance of zero is valid and means the current environment. A missing entry means direct global lookup, not a search through local environments.

In `Environment.java`:

```java
Environment ancestor(int distance) {
    Environment environment = this;
    for (int i = 0; i < distance; i++) {
        environment = environment.enclosing;
    }
    return environment;
}

Object getAt(int distance, String name) {
    return ancestor(distance).values.get(name);
}
```

`ancestor(2)` follows two enclosing references. It does not change the interpreter's current environment; the variable inside the method is a temporary reference. `getAt()` reads only the destination map, unlike the old recursive `get()` that searched by name in every environment.

### 11.4.2 Writing to a variable

```java
@Override
public Object visitAssignExpr(Expr.Assign expr) {
    Object value = evaluate(expr.value);
    Integer distance = locals.get(expr);
    if (distance != null) {
        environment.assignAt(distance, expr.name, value);
    } else {
        globals.assign(expr.name, value);
    }
    return value;
}
```

In `Environment.java`:

```java
void assignAt(int distance, Token name, Object value) {
    ancestor(distance).values.put(name.lexeme, value);
}
```

Assignments evaluate the RHS, then update the already selected binding. They return the assigned value because assignment is an expression in Lox.

**Critical invariant:** the resolver's scope nesting must match the interpreter's runtime environment chain. Extra or missing environments produce wrong distances. Closures still use their captured environment as the parent of the call environment, not the caller's environment.

### 11.4.3 Running the resolver

In `Lox.java`, after scanning and parsing:

```java
if (hadError) return; // Syntax errors
Resolver resolver = new Resolver(interpreter);
resolver.resolve(statements);
if (hadError) return; // Resolution errors (11.5)
interpreter.interpret(statements);
```

Use the same AST objects and interpreter instance for analysis and execution. Re-parsing would produce different expression keys. The resolver's scope stack disappears after analysis, but the interpreter retains the recorded distances.

## 9. Resolution errors (11.5)

The final `declare()` above rejects duplicate names in the **same local scope**, not names in enclosing scopes. Shadowing remains valid. Global redeclarations are allowed (useful in the REPL).

The self-initializer error was already implemented in 11.3.3. Now also reject `return` outside a function, even inside a top-level block.

```java
private enum FunctionType { NONE, FUNCTION }
private FunctionType currentFunction = FunctionType.NONE;

@Override
public Void visitReturnStmt(Stmt.Return stmt) {
    if (currentFunction == FunctionType.NONE) {
        Lox.error(stmt.keyword, "Can't return from top-level code.");
    }
    if (stmt.value != null) resolve(stmt.value);
    return null;
}
```

Why save and restore `enclosingFunction` in `resolveFunction()`? Nested functions. Entering `outer()` saves `NONE`; entering `inner()` saves `FUNCTION`. Leaving `inner()` must restore `FUNCTION`, because we are still inside `outer()`. Leaving `outer()` restores `NONE`. Java's call stack holds those saved contexts. The enum is useful later for methods and initializers.

The final `hadError` check prevents any interpretation after semantic errors. Syntax errors belong to parsing, resolution errors to static analysis, and errors such as undefined globals or invalid operand types to runtime.

## 10. Quick regression tests before moving on

Run the original closure example (section 1): expect `global` twice.

```lox
{
    var a = 10;
    {
        print a; // 10, distance 1
        var a = 20;
        print a; // 20, distance 0
    }
    {
        a = 50; // assignment distance 1
    }
    print a; // 50
}
```

```lox
fun makeCounter() {
    var count = 0;
    fun counter() {
        count = count + 1;
        print count;
    }
    return counter;
}
var c = makeCounter();
c(); // 1
c(); // 2
```

Run these invalid snippets separately: `{ var a = a; }`, `{ var a = 1; var a = 2; }`, `return 10;`. Each should report a resolution error before execution. A function containing a nested function followed by a valid return should still work.

## Final mental model

- **Resolver:** walks statements and expressions, determines which declaration each use refers to, records the distance.
- **Interpreter:** remembers the distance and uses it during execution.
- **Environment:** stores values and follows the specified number of enclosing links.

The main achievement is separating **binding (which variable?)** from **evaluation (what value?)**. This fixes the closure bug and establishes a semantic analysis pass we can extend in Chapters 12 and 13.

Files affected: new `Resolver.java`; modified `Interpreter.java`, `Environment.java`, and `Lox.java`. The notes combine the final Chapter 11 code with selected illustrative examples; they are not a full replacement for the source files. Test outputs are expected results, not results from running the current SeLang repository.
