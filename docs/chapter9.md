# SeLang — Chapter 9: Control Flow

**Reference:** Robert Nystrom, *Crafting Interpreters*, Part II (jlox), Chapter 9, §§9.1–9.5.  
**Study date:** December 1, 2026  
**Purpose:** A refresher for future me, especially after several months away from the code.  
**Scope:** The book's Java tree-walk interpreter, adapted conceptually to SeLang. The actual repository has not been inspected, so identifiers may differ from my implementation.

## 0. If I only have five minutes

- Chapter 8 gave us variables, assignment, expressions, statements, blocks and environments.
- Chapter 9 gives us branching (`if/else`), short-circuit operators (`and/or`) and loops (`while/for`).
- Control flow is special because the interpreter may skip AST subtrees or execute them repeatedly.
- Dangling `else`: the innermost recursive `ifStatement()` call consumes the `else` first. Indentation is irrelevant; braces can force it to belong to the outer `if`.
- `and/or` need a separate `Expr.Logical` node because the right operand must not always be evaluated.
- `while` is implemented with Java's `while`, re-evaluating the condition each iteration.
- `for` is **desugared at parse time** into a block, initializer, while loop and increment. There is no `Stmt.For` or `visitForStmt()` in the book's implementation.
- The key trick: `body = new Stmt.Block(Arrays.asList(body, new Stmt.Expression(increment)))` wraps the old body, rather than replacing or flattening its contents. Even a block of a thousand statements is one `Stmt`.

## 1. Where we were at the end of Chapter 8

Pipeline:

```text
Source code → Scanner → Tokens → Parser → AST → Interpreter
                                                ↕
                                           Environment
```

The scanner recognizes tokens; the parser builds AST objects; the interpreter evaluates expressions and executes statements. The environment stores variable bindings and links to enclosing scopes.

### Expression precedence before Chapter 9

```text
expression()
    ↓
assignment()      =            (lowest precedence; right-associative)
    ↓
equality()        == !=
    ↓
comparison()      > >= < <=
    ↓
term()            + -
    ↓
factor()          * /
    ↓
unary()           ! -          (prefix; recursive)
    ↓
primary()         literals, identifiers, grouping
```

`assignment()` first parses an equality expression and, if it encounters `=`, recursively parses another assignment. It checks whether the left side is an `Expr.Variable`. Thus `a = b = 3` associates as `a = (b = 3)`, while `a + b = 3` is invalid.

### AST classes before Chapter 9

```text
Expr (abstract)
├── Assign    (Token name, Expr value)
├── Binary    (Expr left, Token operator, Expr right)
├── Grouping  (Expr expression)
├── Literal   (Object value)
├── Unary     (Token operator, Expr right)
└── Variable  (Token name)

Stmt (abstract)
├── Block      (List<Stmt> statements)
├── Expression (Expr expression)
├── Print      (Expr expression)
└── Var        (Token name, Expr initializer)
```

Do not confuse the precedence hierarchy (parser methods calling each other) with the Java inheritance hierarchy (AST node types).

An expression produces a value; a statement performs an action. `evaluate(Expr)` returns an `Object`; `execute(Stmt)` dispatches to a statement visitor. `Stmt.Expression` wraps an expression as a statement and discards its result, but any side effects still happen.

## 2. §9.1 — Turing Machines (Briefly)

Before control flow, a valid terminating program basically runs a fixed sequence of statements. It cannot choose between branches or express repetition without writing out each operation.

A Turing machine is a mathematical model, not hardware we have to build. It has a tape of cells (unbounded in the theoretical model), a read/write head, and finite rules/state. Each step reads a symbol, applies a rule, can write a symbol, moves the head and changes state. Turing's model and Alonzo Church's lambda calculus have equivalent computational power.

A language is **Turing-complete** if it can simulate a Turing machine, given sufficient theoretical time and memory. This does not mean it can solve every mathematical problem. The book motivates three ingredients: arithmetic, control flow and arbitrarily large usable memory.

- Arithmetic: already implemented.
- Control flow: this chapter.
- Memory: Lox can concatenate arbitrarily long strings in principle, but does not yet provide access to individual parts of a string. Do not claim that the end of Chapter 9 alone establishes Turing completeness.

A tiny loop can perform a huge amount of computation without growing the source code:

```lox
var i = 0;
while (i < 1000000) {
    i = i + 1;
}
```

Nothing to implement in §9.1; it is motivation for the chapter.

## 3. §9.2 — Conditional execution

New syntax:

```text
ifStmt → "if" "(" expression ")" statement ("else" statement)? ;
```

Add a node specification to `GenerateAst.java` and regenerate `Stmt.java` (or update the equivalent classes consistently):

```java
"If : Expr condition, Stmt thenBranch, Stmt elseBranch"
```

The else branch is optional and stored as Java `null` if absent. This is different from a Lox `nil` literal node.

In `Parser.statement()`, dispatch on `IF` to a method like this (book implementation, formatting adapted):

```java
private Stmt ifStatement() {
    consume(LEFT_PAREN, "Expect '(' after 'if'.");
    Expr condition = expression();
    consume(RIGHT_PAREN, "Expect ')' after if condition.");
    Stmt thenBranch = statement();
    Stmt elseBranch = null;
    if (match(ELSE)) elseBranch = statement();
    return new Stmt.If(condition, thenBranch, elseBranch);
}
```

In `Interpreter.java`:

```java
@Override
public Void visitIfStmt(Stmt.If stmt) {
    if (isTruthy(evaluate(stmt.condition))) {
        execute(stmt.thenBranch);
    } else if (stmt.elseBranch != null) {
        execute(stmt.elseBranch);
    }
    return null;
}
```

The condition is evaluated once. Only the selected branch executes. Lox's truthiness rules: `nil` and `false` are falsey; everything else is truthy (including zero and an empty string).

### The dangling else problem — the thing I asked repeatedly

```lox
if (a)
    if (b)
        print "Hello";
else
    print "World";
```

My indentation suggests that the else belongs to `if (a)`. But Lox ignores indentation! The parser interprets it as:

```lox
if (a) {
    if (b) {
        print "Hello";
    } else {
        print "World";
    }
}
```

Why? Follow the call stack:

```text
outer ifStatement()
  parse condition a
  thenBranch = statement()  ← outer call waits
    inner ifStatement()
      parse condition b
      parse print "Hello";
      match(ELSE) → true; consume else
      parse print "World";
      return inner Stmt.If
  outer call resumes
  match(ELSE) → false (already consumed)
  return outer Stmt.If with elseBranch = null
```

The inner call gets first dibs because the outer call cannot continue until its recursive `statement()` call returns. No special flags or extra lookahead are needed. The grammar remains ambiguous, but the parser chooses a consistent interpretation: **attach else to the nearest preceding unmatched if**.

| a | b | Actual output | Output if else belonged to outer if |
|---|---|---|---|
| true | true | Hello | Hello |
| true | false | World | none |
| false | true | none | World |
| false | false | none | World |

To force the intended outer else, introduce braces:

```lox
if (a) {
    if (b)
        print "Hello";
} else {
    print "World";
}
```

The inner call now sees `RIGHT_BRACE`, not `ELSE`. It returns, the block parser consumes the brace, and the outer call claims `ELSE`. This happens at **parse time**, not based on the runtime values of `a` and `b`.

## 4. §9.3 — Logical operators

### Why not reuse Expr.Binary?

Normal binary expressions evaluate both operands. Logical operators may skip the right operand. For example:

```lox
var x = 10;
false and (x = 20);
print x; // 10
```

The assignment never runs. If we evaluated both sides like ordinary arithmetic, x would incorrectly become 20. This is **short-circuit evaluation** and is a form of control flow.

Add to `GenerateAst.java`:

```java
"Logical : Expr left, Token operator, Expr right"
```

### New precedence hierarchy

```text
expression → assignment
assignment → IDENTIFIER "=" assignment | logic_or
logic_or   → logic_and ("or" logic_and)*
logic_and  → equality ("and" equality)*
equality   → comparison (("!=" | "==") comparison)*
comparison → term ((">" | ">=" | "<" | "<=") term)*
term       → factor (("-" | "+") factor)*
factor     → unary (("/" | "*") unary)*
unary      → ("!" | "-") unary | primary
primary    → NUMBER | STRING | "true" | "false" | "nil"
           | "(" expression ")" | IDENTIFIER
```

`or` has lower precedence than `and`, and both are lower than equality but higher than assignment. Change the first line of `assignment()` from `Expr expr = equality();` to `Expr expr = or();`.

```java
private Expr or() {
    Expr expr = and();
    while (match(OR)) {
        Token operator = previous();
        Expr right = and();
        expr = new Expr.Logical(expr, operator, right);
    }
    return expr;
}

private Expr and() {
    Expr expr = equality();
    while (match(AND)) {
        Token operator = previous();
        Expr right = equality();
        expr = new Expr.Logical(expr, operator, right);
    }
    return expr;
}
```

Both methods are structurally like the existing binary parsing methods. The special behavior is in the interpreter, not the grammar.

```java
@Override
public Object visitLogicalExpr(Expr.Logical expr) {
    Object left = evaluate(expr.left);
    if (expr.operator.type == TokenType.OR) {
        if (isTruthy(left)) return left;
    } else {
        if (!isTruthy(left)) return left;
    }
    return evaluate(expr.right);
}
```

| Operator | Left operand | Behavior |
|---|---|---|
| `or` | truthy | return left; skip right |
| `or` | falsey | evaluate and return right |
| `and` | falsey | return left; skip right |
| `and` | truthy | evaluate and return right |

Lox returns actual operand values, not necessarily booleans. Examples: `"hi" or "bye"` → `"hi"`; `nil or "yes"` → `"yes"`; `"hi" and 123` → `123`; `nil and 123` → `nil`.

## 5. §9.4 — While loops

```text
whileStmt → "while" "(" expression ")" statement ;
```

New AST specification:

```java
"While : Expr condition, Stmt body"
```

Dispatch on `WHILE` in `statement()`.

```java
private Stmt whileStatement() {
    consume(LEFT_PAREN, "Expect '(' after 'while'.");
    Expr condition = expression();
    consume(RIGHT_PAREN, "Expect ')' after condition.");
    Stmt body = statement();
    return new Stmt.While(condition, body);
}

@Override
public Void visitWhileStmt(Stmt.While stmt) {
    while (isTruthy(evaluate(stmt.condition))) {
        execute(stmt.body);
    }
    return null;
}
```

The condition AST is created once by the parser but evaluated every iteration. If it is initially falsey, the body never executes. We do not scan or parse again for each iteration.

## 6. §9.5 — For loops and desugaring (the important part!)

**Desugaring** means translating convenient syntax into more primitive syntax/AST constructs with equivalent behavior. A `for` loop can be expressed using the `while`, `Block`, `Var` and `Expression` statements that we already know how to execute.

```lox
for (var i = 0; i < 3; i = i + 1)
    print i;
```

Conceptually equivalent to:

```lox
{
    var i = 0;
    while (i < 3) {
        print i;
        i = i + 1;
    }
}
```

The parser constructs the equivalent AST directly. It does **not** create source text and send it back through the scanner/parser. No `Stmt.For` and no additional interpreter visitor are required.

### 6.1 Grammar and parsing the four parts

```text
forStmt → "for" "(" (varDecl | exprStmt | ";")
                    expression? ";"
                    expression? ")" statement ;
```

| Part | Java type | Example | When executed |
|---|---|---|---|
| initializer | `Stmt` | `var i = 0;` | once before loop |
| condition | `Expr` | `i < 3` | before each iteration |
| increment | `Expr` | `i = i + 1` | after each completed body |
| body | `Stmt` | `print i;` | each truthy iteration |

All three header clauses can be omitted, but the separators are still required. The body is mandatory.

Initializer: a bare semicolon means absent; `var` starts a declaration; otherwise parse an expression statement. Both `varDeclaration()` and `expressionStatement()` consume the first semicolon. Condition: check for the next semicolon, optionally parse an expression, then consume the separator. Increment: check for `)`, optionally parse an expression, then consume `)`. Finally call `statement()` for the body.

### 6.2 The confusing snippets around the user's pages 240–242

At this point, `initializer`, `condition`, `increment`, and `body` hold AST references, not executed values. We assemble the tree **from the inside out**.

**Step A — append increment after the original body:**

```java
if (increment != null) {
    body = new Stmt.Block(Arrays.asList(
        body,
        new Stmt.Expression(increment)
    ));
}
```

- `new Stmt.Expression(increment)` converts the expression into a statement wrapper, because `Stmt.Block` requires `List<Stmt>`.
- `Arrays.asList(...)` creates a list with two elements, in order: old body, increment statement.
- `new Stmt.Block(...)` creates a block AST node containing that list.
- `body = ...` reassigns the local reference. Java evaluates the right side first, so the old body is preserved as the first child of the new block. It is not destroyed, nor does it become self-referential.

```text
Before: body → Print(i)
After:  body → Block
               ├── Print(i)
               └── Expression(Assign(i, i + 1))
```

**Step B — supply default condition and create while:**

```java
if (condition == null) condition = new Expr.Literal(true);
body = new Stmt.While(condition, body);
```

If omitted, the condition defaults to true (`for (;;)` is an infinite loop absent an interruption/error). The old block becomes the new while node's body.

```text
body → While
       ├── condition: Binary(i < 3)
       └── body: Block
                 ├── Print(i)
                 └── Expression(Assign(i, i + 1))
```

**Step C — prepend initializer:**

```java
if (initializer != null) {
    body = new Stmt.Block(Arrays.asList(initializer, body));
}
return body;
```

The initializer must execute only once, before the entire while loop. The outer block also limits the scope of an initializer-declared variable to the loop.

```text
body → Block
       ├── Var(i, Literal(0))
       └── While
           ├── condition: Binary(i < 3)
           └── body: Block
                     ├── Print(i)
                     └── Expression(Assign(i, i + 1))
```

The variable `body` has evolved through `Stmt.Print → Stmt.Block → Stmt.While → Stmt.Block`. This is legal because each extends `Stmt`. Think of `body` as the current root of the tree being constructed, not necessarily the original loop body anymore.

### 6.3 What if there are FOUR print statements in the loop? (My breakthrough question)

```lox
for (var i = 0; i < 3; i = i + 1) {
    print "Hello";
    print "World";
    print "SeLang";
    print i;
}
```

`Stmt body = statement();` still works! On seeing `{`, the parser calls `block()` and parses declarations/statements until `}`. `statement()` then returns a single `Stmt.Block` holding all four print nodes.

```text
Original body → Block (four children)
                ├── Print("Hello")
                ├── Print("World")
                ├── Print("SeLang")
                └── Print(i)
```

When appending increment, we do **not** add it to the original block's list. We make a new block with exactly two children: the entire original block and the increment statement.

```text
Final AST (expression details abbreviated)
Block [generated outer scope]
├── Var(i, 0)
└── While
    ├── condition: Binary(i < 3)
    └── Block [generated]
        ├── Block [original source body]
        │   ├── Print("Hello")
        │   ├── Print("World")
        │   ├── Print("SeLang")
        │   └── Print(i)
        └── Expression
            └── Assign(i, Binary(i + 1))
```

Exact conceptual equivalent (notice the extra braces):

```lox
{
    var i = 0;
    while (i < 3) {
        {
            print "Hello";
            print "World";
            print "SeLang";
            print i;
        }
        i = i + 1;
    }
}
```

Output:

```text
Hello
World
SeLang
0
Hello
World
SeLang
1
Hello
World
SeLang
2
```

All four prints execute before each increment. The original block's scope ends before the increment executes. This matters if the original body declares a variable that shadows the loop variable. Flattening the original block could change scoping semantics.

This works without any special handling for multiple statements, nested loops or nested ifs. A block containing a thousand statements is still just ONE `Stmt` to its parent. Without braces, only the next single statement is the loop body; indentation cannot extend it.

### 6.4 Complete forStatement() reference

Consolidated from the book's incremental snippets; formatting and comments adapted. Add `import java.util.Arrays;` and dispatch `FOR` in `statement()`.

```java
private Stmt forStatement() {
    consume(LEFT_PAREN, "Expect '(' after 'for'.");

    Stmt initializer;
    if (match(SEMICOLON)) {
        initializer = null;
    } else if (match(VAR)) {
        initializer = varDeclaration();
    } else {
        initializer = expressionStatement();
    }

    Expr condition = null;
    if (!check(SEMICOLON)) condition = expression();
    consume(SEMICOLON, "Expect ';' after loop condition.");

    Expr increment = null;
    if (!check(RIGHT_PAREN)) increment = expression();
    consume(RIGHT_PAREN, "Expect ')' after for clauses.");

    Stmt body = statement();

    // Construct the AST from the inside out.
    if (increment != null) {
        body = new Stmt.Block(Arrays.asList(
            body, new Stmt.Expression(increment)));
    }
    if (condition == null) condition = new Expr.Literal(true);
    body = new Stmt.While(condition, body);
    if (initializer != null) {
        body = new Stmt.Block(Arrays.asList(initializer, body));
    }
    return body;
}
```

Memory aid: **parse I-C-I-B; wrap increment, while, initializer.** Parsing order is not the same as AST construction order or runtime execution order.

## 7. Final grammar and file changes

```text
program     → declaration* EOF ;
declaration → varDecl | statement ;
varDecl     → "var" IDENTIFIER ("=" expression)? ";" ;
statement   → exprStmt | forStmt | ifStmt | printStmt | whileStmt | block ;
exprStmt    → expression ";" ;
printStmt   → "print" expression ";" ;
block       → "{" declaration* "}" ;
ifStmt      → "if" "(" expression ")" statement ("else" statement)? ;
whileStmt   → "while" "(" expression ")" statement ;
forStmt     → "for" "(" (varDecl | exprStmt | ";")
               expression? ";" expression? ")" statement ;
```

The complete expression grammar is in §4 of these notes.

| File | Changes in Chapter 9 |
|---|---|
| `GenerateAst.java` | Add `Stmt.If`, `Stmt.While`, `Expr.Logical` |
| `Stmt.java` | Regenerate statement nodes and visitor interface |
| `Expr.java` | Regenerate expression nodes and visitor interface |
| `Parser.java` | Dispatch IF/WHILE/FOR; add `ifStatement`, `whileStatement`, `forStatement`, `or`, `and`; update `assignment` |
| `Interpreter.java` | Add `visitIfStmt`, `visitWhileStmt`, `visitLogicalExpr`; no for-specific visitor |
| `Scanner.java`, `TokenType.java` | No change if keywords from Chapter 4 are already supported |
| `Environment.java` | Existing block scope behavior is reused |

End of chapter: 7 expression node types and 6 statement node types in the book's implementation. Functions, return statements, classes, and break/continue are not part of the core Chapter 9 implementation. The book offers `break` as an optional challenge; adding it or `continue` later requires considering loop control and desugaring semantics.

## 8. Regression tests to run when returning to this project

These are study/test examples I can run individually after checking the current SeLang syntax. Expected results are based on the book, not on an executed test of my repository.

### Branching and dangling else

```lox
if (true) print "yes"; else print "no";
if (false) print "never";
if (true) if (false) print "A"; else print "B";
if (false) { if (true) print "C"; } else print "D";
// expected: yes, B, D (one per line)
```

### Short circuit and precedence

```lox
var x = 0;
false and (x = 1);
true or (x = 2);
print x;                    // 0
true and (x = 3);
print x;                    // 3
print nil or "fallback";    // fallback
print true or false and false; // true
```

### While and for

```lox
var i = 0;
while (i < 3) {
    print i;
    i = i + 1;
}
for (var j = 0; j < 3; j = j + 1) print j;
// expected: 0, 1, 2, 0, 1, 2
```

### Optional for clauses

```lox
var k = 0;
for (; k < 3;) {
    print k;
    k = k + 1;
}
// expected: 0, 1, 2
```

### Scope and original block preservation

```lox
var i = 99;
for (var i = 0; i < 2; i = i + 1) {
    var i = 42;
    print i;
}
print i;
// expected: 42, 42, 99
```

This shadowing test particularly checks that the increment is outside the original body block and that the initializer is scoped to the loop.

### Algorithm milestone: Fibonacci

```lox
var a = 0;
var b = 1;
for (var n = 0; n < 8; n = n + 1) {
    print a;
    var next = a + b;
    a = b;
    b = next;
}
// expected: 0, 1, 1, 2, 3, 5, 8, 13
```

## 9. Self-check before moving on to Chapter 10

Try answering these without reading the earlier sections:

1. Why is a Turing machine relevant to control flow? Why is Chapter 9 alone not a proof of Turing completeness?
2. Why does `else` attach to the inner if? Which exact Java call makes the outer parser wait?
3. How do braces force the opposite interpretation?
4. Why is `Expr.Logical` separate from `Expr.Binary`? What does `nil or "hello"` return?
5. Which methods sit between `assignment()` and `equality()` now?
6. Is a while condition parsed every iteration, or only evaluated every iteration?
7. Why is increment an `Expr`, but initializer and body are `Stmt`?
8. What does `body = new Stmt.Block(Arrays.asList(body, ...))` do to the old reference?
9. Why are there two nested blocks when the original for body already contains braces?
10. Why does the initializer need an outer block? Why is no for visitor needed?

If I can reconstruct `forStatement()` from the four parsed components and the three wrapping operations, I understand the chapter.

---

**Source and limitations:** Based on *Crafting Interpreters*, Chapter 9 and the Chapter 8 baseline, plus the questions and explanations from this study session. Examples, ASCII trees, memory aids and regression tests are explanatory additions. The page numbers 240–242 refer to the user's study reference; section numbers are the more reliable locator across editions/PDF viewers. This is a conceptual study record, not confirmation that my local SeLang code is complete or that the tests have been run. Next chapter: Chapter 10 — Functions.
