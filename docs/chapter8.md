# Chapter 8 — Statements and State
> SeLang / Crafting Interpreters revision notes | Book §8.1–8.5, PDF pp. 180–221

## 1. What this chapter adds
Chapter 7 evaluates a single expression. Chapter 8 runs whole programs: statements, variable declarations, reads, assignments and nested scopes.

```text
Source → Scanner → Tokens → Parser → List<Stmt> → Interpreter
                                                   ↕
                                              Environment(s)
```
Expressions produce values; statements execute actions (printing, modifying state, etc.).
`print 2 + 3;` is a statement containing an expression. `2 + 3;` evaluates and discards the result.

## 2. Statements (§8.1) and final AST definitions
At first add `Expression` and `Print` to a new Stmt hierarchy. Add `Var`/`Variable` in §8.2, `Assign` in §8.4, and `Block` in §8.5.
**End-of-chapter GenerateAst.java:**
```java
defineAst(outputDir, "Expr", Arrays.asList(
    "Assign   : Token name, Expr value",
    "Binary   : Expr left, Token operator, Expr right",
    "Grouping : Expr expression",
    "Literal  : Object value",
    "Unary    : Token operator, Expr right",
    "Variable : Token name"
));
defineAst(outputDir, "Stmt", Arrays.asList(
    "Block      : List<Stmt> statements",
    "Expression : Expr expression",
    "Print      : Expr expression",
    "Var        : Token name, Expr initializer"
));
```
Regenerate both files (generator emits `import java.util.List;`). No new generator algorithm needed.
`Expr` and `Stmt` are independent hierarchies; a Stmt can contain an Expr but does not extend it.

### Two Visitors, one Interpreter
```java
class Interpreter implements Expr.Visitor<Object>, Stmt.Visitor<Void> {
    private Object evaluate(Expr expr) { return expr.accept(this); }
    private void execute(Stmt stmt) { stmt.accept(this); }
    // All visit methods belong here.
}
```
Recall `<R> R accept(Visitor<R> visitor)`: declare generic R, return R, receive Visitor<R>.
Each AST class's accept dispatches to its corresponding visit method. `Object` means runtime value; `Void` means no meaningful result (`return null`). Java `void` cannot be a generic argument.
```java
@Override
public Void visitPrintStmt(Stmt.Print stmt) {
    Object value = evaluate(stmt.expression);
    System.out.println(stringify(value));
    return null;
}
@Override
public Void visitExpressionStmt(Stmt.Expression stmt) {
    evaluate(stmt.expression);
    return null;
}
```
`print 10 + 20;` → execute(Print) → accept → visitPrintStmt → evaluate(Binary) → visitBinaryExpr → 30 → print.
A statement visitor uses the existing expression visitor whenever it needs a value.

## 3. Parser changes and grammar (§8.1–8.2, §8.4–8.5)
Final grammar additions (lower precedence rules from Chapter 6 unchanged):
```text
program     → declaration* EOF ;
declaration → varDecl | statement ;
varDecl     → "var" IDENTIFIER ( "=" expression )? ";" ;
statement   → exprStmt | printStmt | block ;
exprStmt    → expression ";" ;
printStmt   → "print" expression ";" ;
block       → "{" declaration* "}" ;
expression  → assignment ;
assignment  → IDENTIFIER "=" assignment | equality ;
primary     → NUMBER | STRING | "true" | "false" | "nil"
            | "(" expression ")" | IDENTIFIER ;
```
`*` = zero or more; `?` = optional; `|` = alternatives. A declaration has stricter placement than an ordinary statement (relevant when adding control flow).
```java
List<Stmt> parse() {
    List<Stmt> statements = new ArrayList<>();
    while (!isAtEnd()) statements.add(declaration());
    return statements;
}
private Stmt declaration() {
    try {
        if (match(VAR)) return varDeclaration();
        return statement();
    } catch (ParseError error) {
        synchronize();
        return null;
    }
}
private Stmt statement() {
    if (match(PRINT)) return printStatement();
    if (match(LEFT_BRACE)) return new Stmt.Block(block());
    return expressionStatement();
}
private Stmt printStatement() {
    Expr value = expression();
    consume(SEMICOLON, "Expect ';' after value.");
    return new Stmt.Print(value);
}
private Stmt expressionStatement() {
    Expr expr = expression();
    consume(SEMICOLON, "Expect ';' after expression.");
    return new Stmt.Expression(expr);
}
private Stmt varDeclaration() {
    Token name = consume(IDENTIFIER, "Expect variable name.");
    Expr initializer = null;
    if (match(EQUAL)) initializer = expression();
    consume(SEMICOLON, "Expect ';' after variable declaration.");
    return new Stmt.Var(name, initializer);
}
```
In `primary()`, add `if (match(IDENTIFIER)) return new Expr.Variable(previous());`.
Parser creates AST nodes only; it never evaluates initializers or accesses the Environment.
`declaration()` is the error-recovery boundary; the driver must not interpret if `hadError` is set.

## 4. Global variables and environments (§8.2–8.3)
`Stmt.Var` stores a name Token and optional initializer Expr; `Expr.Variable` stores just a name Token.
The Environment is runtime storage (`HashMap<String, Object>`), not an AST or a token list.
Initially it has no enclosing scope; see §8 below for the completed implementation.

### visitVarStmt — line-by-line mental model
```java
@Override
public Void visitVarStmt(Stmt.Var stmt) {
    Object value = null;
    if (stmt.initializer != null) {
        value = evaluate(stmt.initializer);
    }
    environment.define(stmt.name.lexeme, value);
    return null;
}
@Override
public Object visitVariableExpr(Expr.Variable expr) {
    return environment.get(expr.name);
}
```
For `var age = 10 + 12;`: `stmt.name` = identifier Token, `stmt.initializer` = Binary AST. Start with null; if initializer exists, evaluate its tree using Chapter 7's visitor; extract lexeme `"age"`; insert `age → 22.0` into map. Return null because this is a statement, NOT because age is nil.
For `var age;`, initializer is absent (null); stored value is Lox nil. `var age = nil;` has an actual Literal AST whose evaluation returns null. Distinguish absent AST from a nil value.
`var a = 10; var b = a + 20;` reads a via visitVariableExpr while evaluating b, then stores b = 30.
Use `containsKey()`, not `get() != null`: a declared variable may legitimately contain nil.
Declarations can overwrite an existing name in the same environment (including global redeclaration).

### Why undefined variables are runtime errors (isOdd/isEven confusion)
```lox
fun isOdd(n) { if (n == 0) return false; return isEven(n - 1); }
fun isEven(n) { if (n == 0) return true; return isOdd(n - 1); }
print isOdd(5); // true, once functions/control flow are implemented
```
Mutual recursion means the two functions call each other. A strict source-order declaration-before-reference check rejects whichever function comes first. But declaring a function does not execute its body; both names exist when the call runs. Referencing a name in source is different from evaluating that reference.
`print a; var a = 10;` fails at runtime because the read occurs too early. Lox deliberately defers undefined global checks. Other languages may collect declarations first or use forward declarations. Function support is not implemented in Chapter 8; this is a design example.

## 5. Assignment syntax (§8.4.1) — the tricky part
`var a = 10;` declares; `a = 20;` modifies; `a` reads.
Assignment is an **expression** in Lox: it modifies state (side effect) AND returns the assigned value. `print a = 20;` prints 20. No implicit declaration via assignment.

### Precedence and associativity
`expression → assignment → equality → comparison → term → factor → unary → primary`.
Assignment is lowest precedence: `a = 2 + 3 * 4` means `a = (2 + (3 * 4))`.
`a = b = 10` means `a = (b = 10)` (right associative). Use recursion for RHS instead of the loop used for left-associative subtraction.

### l-value vs r-value, and single-token lookahead
In `a = b + 10`, the LHS identifies a storage destination (l-value); RHS computes a value (r-value). Do not evaluate `a` to its old value. Thus Assign stores a Token name, not a normal left Expr.
The parser cannot always identify an assignment before reading its LHS (future example: `makeList().head.next = node`). Solution: parse the LHS as a normal expression; when `=` appears, convert that AST into an assignment target. No backtracking or unlimited lookahead.
```java
private Expr expression() { return assignment(); }
private Expr assignment() {
    Expr expr = equality();
    if (match(EQUAL)) {
        Token equals = previous();
        Expr value = assignment();
        if (expr instanceof Expr.Variable) {
            Token name = ((Expr.Variable) expr).name;
            return new Expr.Assign(name, value);
        }
        error(equals, "Invalid assignment target.");
    }
    return expr;
}
```
- `equality()` consumes higher-precedence syntax, stopping at `=` (not `==`). No `=`? Return original Expr.
- `match(EQUAL)` consumes `=`. Save its Token now for error reporting, before recursive parsing advances.
- RHS recursion builds nested Assign nodes. `instanceof` checks the LHS type; cast to access the `name` field safely.
- Invalid targets (`a+b=3`, `10=3`, `(a)=3`) report a syntax error without throwing: parser is not lost and needn't synchronize. Keeping Grouping AST nodes lets us distinguish `a` from `(a)`.
- Cover grammar: a broader grammar accepting both expressions and assignment targets, validated once `=` is known. In Lox all valid assignment targets already fit expression syntax; no separate cover grammar is needed here.

```text
Parse a = b = 10:
assignment #1: Variable(a), consume =, recurse
  assignment #2: Variable(b), consume =, recurse
    assignment #3: Literal(10), no =, return Literal(10)
  return Assign(b, Literal(10))
return Assign(a, Assign(b, Literal(10)))
```
This builds syntax only. Execution later assigns b first, then a.

## 6. Assignment semantics (§8.4.2)
```java
@Override
public Object visitAssignExpr(Expr.Assign expr) {
    Object value = evaluate(expr.value);
    environment.assign(expr.name, value);
    return value;
}
```
`define()` creates/redefines a name; `assign()` updates an existing name or throws RuntimeError. `get()` retrieves an existing value or throws RuntimeError.
`10 = 20` is a syntax error; `a = 20` with no declared a is a runtime error. RHS evaluation happens before updating the target.

## 7. Scope and shadowing (§8.5)
Lexical/static scope: source structure determines visibility. Dynamic scope would instead depend on the runtime calling context. Lox uses lexical scope; Chapter 11 completes name resolution for closures.
Every `{ ... }` block gets a fresh Environment linked to its enclosing environment (parent-pointer chain, called a cactus stack in the book).
```lox
var a = "global";
{
    var a = "local";
    print a; // local
}
print a; // global
```
Shadowing hides the outer binding without overwriting it. One shared HashMap with deletion on block exit would destroy outer bindings.
`define()` writes only to current scope. `get()` and `assign()` search current → enclosing → ... → global; first matching binding wins.

## 8. Final Environment.java (end of Chapter 8)
```java
import java.util.HashMap;
import java.util.Map;
class Environment {
    final Environment enclosing;
    private final Map<String, Object> values = new HashMap<>();
    Environment() { enclosing = null; }
    Environment(Environment enclosing) { this.enclosing = enclosing; }
    void define(String name, Object value) { values.put(name, value); }
    Object get(Token name) {
        if (values.containsKey(name.lexeme)) return values.get(name.lexeme);
        if (enclosing != null) return enclosing.get(name);
        throw new RuntimeError(name, "Undefined variable '" + name.lexeme + "'.");
    }
    void assign(Token name, Object value) {
        if (values.containsKey(name.lexeme)) {
            values.put(name.lexeme, value);
            return;
        }
        if (enclosing != null) { enclosing.assign(name, value); return; }
        throw new RuntimeError(name, "Undefined variable '" + name.lexeme + "'.");
    }
}
```

## 9. Parsing and executing blocks (§8.5.2)
```java
// Parser.java (opening brace already consumed by statement())
private List<Stmt> block() {
    List<Stmt> statements = new ArrayList<>();
    while (!check(RIGHT_BRACE) && !isAtEnd()) statements.add(declaration());
    consume(RIGHT_BRACE, "Expect '}' after block.");
    return statements;
}
// Interpreter.java
private Environment environment = new Environment();
@Override
public Void visitBlockStmt(Stmt.Block stmt) {
    executeBlock(stmt.statements, new Environment(environment));
    return null;
}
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
`isAtEnd()` prevents infinite parsing when `}` is missing. `block()` returns a list for reuse by future function parsing.
`this.environment` is the Interpreter field (current scope); parameter `environment` is the new block scope. `finally` restores the old scope even on RuntimeError. Outer state survives block exit.

## 10. Driver changes, tests and restart checklist
Change `interpret(Expr)` to `interpret(List<Stmt>)`: try executing each statement, catch RuntimeError and report via driver. In `Lox.run()`, get `List<Stmt> statements = parser.parse()`, stop on `hadError`, call `interpreter.interpret(statements)`. Keep one interpreter for REPL persistence; use explicit `print` now, semicolons required.

| Test (independent programs) | Expected |
|---|---|
| `var a = 1; var b = 2; print a+b;` | 3 |
| `var a; print a;` | nil |
| `var a=0; var b=0; print a=b=10; print b;` | 10, 10 |
| `var a=1; { var a=2; print a; } print a;` | 2, 1 |
| `var a=1; { a=2; } print a;` | 2 |
| `{ var x=1; } print x;` | Runtime error |
| `a=10;` | Runtime error if a undefined |
| `(a)=3;` | Syntax error |
| `var a=1; { var a=a+2; print a; }` | 3 at Chapter 8; later local resolver rejects self-initializer |

Files: `GenerateAst.java`, generated `Expr.java`/`Stmt.java`, `Parser.java`, `Interpreter.java`, new `Environment.java`, driver `Lox.java`. Update AstPrinter visitors if retained. Names/packages in SeLang may differ from the book.
Next: Chapter 9 control flow (if, logical operators, while, for). No functions/classes yet.
**Mental model:** Parser builds syntax; statement visitor executes; expression visitor evaluates; Environment stores bindings; scope chain controls visibility.
