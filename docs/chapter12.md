# SeLang — Chapter 12: Classes

> **Future Selith:** You finished this chapter in December 2026. If you come back four months later and cannot remember what the hell `closure`, `enclosing`, `bind()` or `isInitializer` mean, start here. You do not need to reread the entire chapter to recover the architecture.

**Status:** Implemented (as reported in the study chat). **Source:** Robert Nystrom, *Crafting Interpreters*, Chapter 12, uploaded PDF pages 316–360 (one-based PDF viewer numbering). The implementation ends before the optional challenges and design note. These notes use the book's Java identifiers and original teaching examples written for SeLang; actual repository names and test results have not been independently inspected. Inheritance is Chapter 13 and is not assumed here.

## Contents

- [1. Quick mental model](#1-quick-mental-model)
- [2. Section-by-section implementation](#2-section-by-section-implementation)
- [3. Closures, enclosing and this — the important part](#3-closures-enclosing-and-this--the-important-part)
- [4. Complete runtime code reference](#4-complete-runtime-code-reference)
- [5. Resolver and parser reference](#5-resolver-and-parser-reference)
- [6. Trace an entire program](#6-trace-an-entire-program)
- [7. Questions I asked while implementing](#7-questions-i-asked-while-implementing)
- [8. Regression tests and debugging](#8-regression-tests-and-debugging)
- [9. Before moving to Chapter 13](#9-before-moving-to-chapter-13)

## 1. Quick mental model

Chapter 12 adds OOP to a previously procedural interpreter. The three ingredients are object state (fields), shared behaviour (methods), and construction (allocation + initialization). `this` connects a method to its object's state.

```lox
class Student {
    init(name) {
        this.name = name;
    }
    introduce() {
        print this.name;
    }
}
var s1 = Student("Selith");
var s2 = Student("John");
var f = s1.introduce;
f();               // Selith
s2.introduce();     // John
```

| Object / field | What it actually represents |
|---|---|
| `Stmt.Class` | Syntax: class name token and list of method declarations |
| `Stmt.Function` | Syntax: method/function name, parameters and body |
| `LoxClass` | Runtime class object, callable, owns shared method map |
| `LoxInstance` | Runtime instance, refers to its class, owns its own field map |
| `LoxFunction` | Callable function: declaration + captured environment + initializer flag |
| `Environment.values` | Name-to-value map for lexical variables |
| `Environment.enclosing` | Reference to parent lexical environment |
| `LoxFunction.closure` | Reference to the environment captured by a function |
| `Resolver.scopes` | Static stack of name-to-defined-status maps, NOT actual runtime values |
| `Interpreter.locals` | Expression-to-lexical-distance map calculated by resolver |

```text
                  LoxClass: Student
                  methods:
                    init -> LoxFunction
                    introduce -> LoxFunction
                       ^            ^
                       | klass      | klass
               LoxInstance s1    LoxInstance s2
               fields:           fields:
                 name: Selith      name: John
```

**Key invariants:** methods are shared through the class; fields belong to individual instances; a bound method has its own receiver environment; the resolver and runtime environment chains must agree. No `new` keyword is required in Lox. Classes are first-class callable objects. Fields need not be declared in a class and can be added dynamically.

## 2. Section-by-section implementation

The page references are section starting pages in the uploaded PDF. Effort ratings are subjective study estimates from our discussion, not book measurements.

| Section | Starts | Understanding /10 | Coding /10 | Main outcome |
|---|---:|---:|---:|---|
| 12.1 OOP and Classes | 316 | 2 | 0 | Know class-based OOP model |
| 12.2 Class Declarations | 318 | 4 | 6 | Parse and execute class declarations |
| 12.3 Creating Instances | 322 | 3 | 3 | Classes callable, allocate instances |
| 12.4 Properties on Instances | 325 | 6 | 9 | Dynamic fields, getters and setters |
| 12.5 Methods on Classes | 334 | 7 | 5 | Store and retrieve methods |
| 12.6 This | 341 | 10 | 7 | Bind methods to receivers |
| 12.7 Constructors and Initializers | 350 | 8 | 7 | Initialize new instances and enforce returns |

### 12.1 — OOP and Classes

The book chooses class-based OOP rather than prototypes or multimethods. A class specifies behaviour shared by instances; each instance has independent state. Inheritance is deferred to Chapter 13. The chapter deliberately uses a minimal object model without static methods or declared instance fields.

### 12.2 — Class Declarations

```text
declaration -> classDecl | funDecl | varDecl | statement ;
classDecl   -> "class" IDENTIFIER "{" function* "}" ;
function    -> IDENTIFIER "(" parameters? ")" block ;
```

- Add `Class : Token name, List<Stmt.Function> methods` to the statement AST generator.
- `Parser.declaration()` detects `CLASS`; `classDeclaration()` collects methods with existing `function("method")`. No `fun` keyword before methods. Check EOF as well as `}` to avoid an infinite loop on malformed input.
- Resolver initially declares and defines the class name. Later it also resolves its methods (12.5–12.7).
- Interpreter first defines the name with `null`, creates the class object, then assigns it to the name. This two-stage binding permits references to the class within its own methods; the captured environment is shared, not copied.
- Initially `LoxClass` contains only `name` and `toString()`; later sections add methods and callability.

```lox
class Student {}
print Student; // Student
```

A class declaration creates a class object, not an instance. Method bodies do not run during declaration.

### 12.3 — Creating Instances

Implement `LoxCallable` on `LoxClass`. Initially `arity()` is 0 and `call()` returns `new LoxInstance(this)`. Java's `this` here is the class object. The instance stores a reference to that class. The existing `Expr.Call` interpreter already checks callability, arity and invokes `call()`; no new call syntax is needed.

```lox
class Student {}
var s = Student();
print s; // Student instance
```

`Student` evaluates to a class; `Student()` evaluates to an instance. The class and each instance are distinct runtime objects. The instance itself is not callable in standard Chapter 12 Lox.

### 12.4 — Properties on Instances

#### 12.4.1 Get expressions

Fields are stored in `Map<String, Object> fields` inside **each** `LoxInstance`. A field's name is a string key; its value may be any Lox value, including `nil` or a callable.

```text
call -> primary ( "(" arguments? ")" | "." IDENTIFIER )* ;
Get  : Expr object, Token name
```

The parser's existing `call()` loop consumes dots and parentheses at the same precedence. `getStudent().friend.name` becomes `Get(Get(Call(Variable(getStudent)), friend), name)`.

The resolver resolves the object expression only, because a property name is not a lexical variable. The interpreter evaluates the object, checks it is a `LoxInstance`, then asks that instance for the property. Missing fields initially raise a runtime error. In 12.5 this lookup gains a method fallback.

Use `containsKey()` before `get()`: a field that exists and contains Lox `nil` (Java `null`) is not an undefined field.

#### 12.4.2 Set expressions

```text
assignment -> ( call "." )? IDENTIFIER "=" assignment | logic_or ;
Set : Expr object, Token name, Expr value
```

The parser cannot know immediately whether `s.name` is a get or the left side of an assignment. Parse it as `Expr.Get` first, then transform it into `Expr.Set` when `=` is encountered. Reuse the object and name; attach the parsed RHS. For `a.b.c = x`, only `.c` is a setter; `a.b` is a get.

The resolver resolves `value` then `object`; it does not resolve the property name. Runtime execution has a specific order: evaluate object, validate instance type, evaluate RHS, write the field, return assigned value. This matters if expressions have side effects. The static traversal order is not runtime execution order.

```lox
var s = Student(); // assuming class has no initializer parameters
s.age = 21;
print s.age;       // 21
print s.age = 22;  // 22
```

A field can be added or overwritten without prior declaration. A missing read is an error, not a default `nil`. The actual storage operations are just `fields.put()` and `fields.get()`; everything else integrates those operations into the language pipeline.

### 12.5 — Methods on Classes

- Add `Map<String, LoxFunction> methods` to `LoxClass`, and `findMethod(String name)`.
- Resolve each method body using existing `resolveFunction(method, FunctionType.METHOD)`; this resolves parameters and locals as usual.
- During class declaration, turn every `Stmt.Function` into a `LoxFunction`, capture the current environment, and put it in the method map under its name.
- Extend `LoxInstance.get()` to search fields first, then class methods, then raise an undefined-property error.

**Field vs property:** a field is stored state on the instance; a property is something retrieved through dot notation, which could be a field or a method. Every field is a property, but not every property is a field.

```text
s.study()  =  Call(Get(Variable(s), study), [])
```

A method call is NOT a new AST type. Get returns a callable; Call invokes it. `var f = s.study; f();` is equivalent for this purpose. Ordinary functions can also be stored in instance fields and invoked using the same syntax. Fields shadow same-named methods, including a field containing `nil`. A field containing a string cannot be called.

At the end of 12.5, methods have their original lexical closure, but no receiver binding yet. The book discusses bound-method semantics here and implements them in 12.6.

### 12.6 — This (the chapter of fire)

The problem: `var f = s.introduce; f();` must still know which instance it belongs to, even though the call site no longer mentions `s`.

Solution: when accessing a method through an instance, create a new environment with `this` bound to that instance, and return a new `LoxFunction` with the same declaration and the new environment as its closure. Its enclosing link points to the method's original closure. See Section 3 below for the detailed mental model.

Implementation changes:

- AST: `This : Token keyword`.
- Parser: handle `THIS` in `primary()`; scanner already recognizes the keyword.
- Resolver: open an implicit scope with `this -> true` outside each method's own function scope; resolve `Expr.This` like a variable.
- `LoxFunction.bind(instance)` creates the binding environment and new function.
- `LoxInstance.get()` returns `method.bind(this)` for a class method. It does NOT bind callable values retrieved from instance fields.
- Interpreter: `visitThisExpr()` uses existing `lookUpVariable()`.

#### 12.6.1 Invalid uses of this

Track `currentClass` with `ClassType.NONE` and `CLASS`. Save the previous class context when entering a class, restore it when leaving (nested classes must work). Reject `this` outside a class in the resolver. A nested function inside a method can access the receiver via normal closure semantics; no special extra implementation is needed.

### 12.7 — Constructors and Initializers

Construction = allocation + initialization. Allocation already worked in 12.3. Now `LoxClass.call()` creates the instance, searches for a method named `init`, binds it to the instance, invokes it with the provided arguments, and returns the instance. `LoxClass.arity()` delegates to `init.arity()` if present; otherwise zero. The existing call visitor checks arity before allocation.

#### 12.7.1 Invoking init() directly

`var s = Student("Selith"); s.init("John");` is legal. It runs the initializer on the existing object, not a new one. Lox specifies that `init()` returns its bound instance on successful completion, even when called directly. The book chooses this partly to simplify clox compatibility.

Add `isInitializer` to `LoxFunction`. Ordinary `fun init() { ... }` is NOT an initializer; only methods named `init` get the flag. Preserve it in `bind()`. On normal completion, return `closure.getAt(0, "this")` instead of `null`.

#### 12.7.2 Returning from init()

Explicit value returns are illegal in initializers, including `return nil;` and `return this;`. Empty `return;` is allowed. The resolver distinguishes `FunctionType.INITIALIZER` from ordinary methods/functions and rejects return statements with a non-null AST value. At runtime, the existing `Return` exception catch also returns `this` for initializers, so both normal completion and an empty early return yield the same instance.

| Runtime callable | Fall through | Explicit return |
|---|---|---|
| Ordinary function/method | `nil` | User-specified value (or `nil` for empty return) |
| Initializer | Bound instance | Bound instance for empty return; value return rejected statically |
| Class call | Newly allocated, initialized instance | Not applicable |

An exception/runtime error during initialization is not a successful return and is not swallowed by these rules.

## 3. Closures, enclosing and this — the important part

### 3.1 What is an environment? What is enclosing?

An environment is a Java object containing a map of lexical variables and a reference to its parent. It is not the same as an instance's field map.

```java
class Environment {
    final Environment enclosing;
    private final Map<String, Object> values = new HashMap<>();

    Environment() { enclosing = null; }
    Environment(Environment enclosing) { this.enclosing = enclosing; }
    // Existing define(), get(), assign(), getAt(), assignAt(), etc.
}
```

```lox
var a = 10;
{
    var b = 20;
    {
        var c = 30;
        print a + b + c; // 60
    }
}
```

```text
Current environment {c:30}
    | enclosing
    v
Parent environment {b:20}
    | enclosing
    v
Global environment {a:10}
    | enclosing
    v
   null
```

`enclosing` points to the parent lexical environment, not the caller's environment. `getAt(0, name)` searches the starting environment's map; `getAt(1, name)` follows one enclosing link; `getAt(2, name)` follows two. The resolver supplies distances for local expressions; globals are handled separately in `lookUpVariable()`.

### 3.2 What IS a closure?

A closure is a function together with its captured lexical environment. The Java field `LoxFunction.closure` stores specifically the environment reference, not the whole function. It remembers where the function was created, rather than where it is called from.

```lox
fun outer() {
    var x = 10;
    fun inner() {
        print x;
    }
    x = 50;
    return inner;
}
var f = outer();
f(); // 50, NOT 10
```

1. Calling `outer()` creates a call environment containing `x`.
2. Declaring `inner` creates a `LoxFunction` whose closure points to that environment.
3. Updating `x` updates the same map; the closure did not copy `x`.
4. Returning `inner` leaves that environment reachable through the returned function, even though `outer()` is no longer executing.
5. Calling `f()` creates a fresh call environment whose parent is the captured environment. It can still read `x`.

```text
f: LoxFunction --closure--> outer call environment {x:50}
                                      | enclosing
                                      v
                                global environment

When f() runs:
inner call environment --enclosing--> outer call environment
```

The environment is a heap object. Java garbage collection can reclaim it only after it becomes unreachable. Leaving a function does not necessarily destroy its captured environment.

| | enclosing | closure |
|---|---|---|
| Owned by | Environment | LoxFunction |
| Java type | Environment | Environment |
| Means | My parent environment | Environment this function captured |
| Created/assigned | When an environment is constructed | When a function is constructed or bound |

### 3.3 The three moments in the life of a method

Assume a class at global scope:

```lox
class Student {
    init(name) { this.name = name; }
    introduce() { print this.name; }
}
var s1 = Student("Selith");
var f = s1.introduce;
f();
```

The original `introduce` method in the class map is not modified by binding.

**A. Class declaration:** create the original method. It captures the surrounding environment (global here).

```text
Student.methods["introduce"] -> original LoxFunction
                                  | closure
                                  v
                                 Global
```

**B. Method retrieval:** evaluating `s1.introduce` calls `LoxInstance.get()`, which finds a class method and calls `method.bind(this)`.

```java
LoxFunction bind(LoxInstance instance) {
    Environment environment = new Environment(closure);
    environment.define("this", instance);
    return new LoxFunction(declaration, environment, isInitializer);
}
```

- `new Environment(closure)` creates a fresh environment with `enclosing =` the original method's captured environment.
- `define("this", instance)` stores the receiver reference, not a copy of the object.
- The new function has the same declaration and initializer flag but a different closure.

```text
f: bound LoxFunction
    | closure
    v
Binding environment {this -> s1}
    | enclosing
    v
Global environment
```

**C. Invocation:** the ordinary `LoxFunction.call()` creates a fresh call environment using the bound function's closure as the parent.

```text
Call environment {parameters, locals}   <-- depth 0
    | enclosing
    v
Binding environment {this -> s1}       <-- depth 1
    | enclosing
    v
Original declaration environment
```

`this.name` first evaluates `this` (lexical lookup), then performs a property lookup on the instance. The instance field is not stored in the environment. Only the receiver reference is.

### 3.4 Multiple instances and multiple bindings

**One middle environment per successful class-method retrieval, NOT per instance, NOT per class.** No new binding is needed when reading a field that happens to contain a previously bound method.

```lox
var f1 = s1.introduce;
var f2 = s2.introduce;
var f3 = s1.introduce;
var g = f1;
```

```text
f1 -> BoundFunction A -> Env A {this:s1} --enclosing--+
g  ----^                                            |
f2 -> BoundFunction B -> Env B {this:s2} --enclosing--+--> original closure
f3 -> BoundFunction C -> Env C {this:s1} --enclosing--+
```

There are 2 instances, 3 bound functions and 3 middle environments from these retrievals. `g = f1` copies the reference, not the function or its closure. This count excludes any separate initializer bindings that occurred during instance construction.

Calling `f1()` repeatedly creates a new call environment each time, but reuses Env A. Calling `s1.introduce()` repeatedly performs both a fresh retrieval and a fresh call each time. Temporary functions and environments can be garbage collected when unreachable.

If you mutate `s1.name` after binding, `f1()` sees the new name. If you instead reassign the variable `s1` to a different instance, `f1` still points to the original instance. The closure stores the object reference, not a reference to the variable named `s1`.

```lox
s2.introduce = s1.introduce;
s2.introduce(); // prints the original s1's name, NOT s2's name
```

Why? Retrieval of `s1.introduce` binds to s1. Assignment stores that callable as a field. Reading that field returns it unchanged; no second binding happens.

### 3.5 Resolver scopes MUST match runtime environments

```text
Static resolver                    Runtime interpreter
----------------                   -------------------
Method scope                       Method call environment
  name -> true                       name -> actual argument
      |                                  | enclosing
Implicit this scope                Binding environment
  this -> true                       this -> actual LoxInstance
      |                                  | enclosing
Outer lexical scopes               Original declaration environment(s)
```

The resolver does not create actual instances or runtime environments. `scopes.peek().put("this", true)` merely records that `this` is a defined local binding. A `true` here is bookkeeping, not the value of `this`.

In a method body with no extra nested scopes, `this` resolves at distance 1. Add a nested block or function and the distance may increase. In the global declaration example, the global environment is outside this chain of resolver-tracked local scopes.

A nested callback works automatically:

```lox
class Student {
    callback() {
        fun f() { print this.name; }
        return f;
    }
}
var s = Student();
s.name = "Selith";
var f = s.callback();
f(); // Selith
```

```text
f call environment (depth 0)
  -> callback call environment (depth 1)
     -> binding environment (depth 2): this -> s
        -> original declaration environment
```

### 3.6 Why initializer return uses closure.getAt(0, "this")

From a method's call environment, `this` is typically one link out. But the **bound function's closure itself already points to the middle environment**, so `closure.getAt(0, "this")` needs zero links. It is equivalent to `environment.getAt(1, "this")` for that function's own call environment. This works even after the interpreter restores its previous current environment when the body finishes.

## 4. Complete runtime code reference

These are Chapter 12 end-state excerpts in the book's naming conventions (omit package/import statements and unrelated preexisting methods). They are not a replacement for your repository files. Required imports include `java.util.Map`, `HashMap`, and `List` where used.

### LoxClass.java

```java
class LoxClass implements LoxCallable {
    final String name;
    private final Map<String, LoxFunction> methods;

    LoxClass(String name, Map<String, LoxFunction> methods) {
        this.name = name;
        this.methods = methods;
    }

    LoxFunction findMethod(String name) {
        if (methods.containsKey(name)) return methods.get(name);
        return null;
    }

    @Override
    public int arity() {
        LoxFunction initializer = findMethod("init");
        if (initializer == null) return 0;
        return initializer.arity();
    }

    @Override
    public Object call(Interpreter interpreter, List<Object> arguments) {
        LoxInstance instance = new LoxInstance(this);
        LoxFunction initializer = findMethod("init");
        if (initializer != null) {
            initializer.bind(instance).call(interpreter, arguments);
        }
        return instance;
    }

    @Override
    public String toString() { return name; }
}
```

### LoxInstance.java

```java
class LoxInstance {
    private LoxClass klass;
    private final Map<String, Object> fields = new HashMap<>();

    LoxInstance(LoxClass klass) { this.klass = klass; }

    Object get(Token name) {
        if (fields.containsKey(name.lexeme)) return fields.get(name.lexeme);
        LoxFunction method = klass.findMethod(name.lexeme);
        if (method != null) return method.bind(this);
        throw new RuntimeError(name, "Undefined property '" + name.lexeme + "'.");
    }

    void set(Token name, Object value) {
        fields.put(name.lexeme, value);
    }

    @Override
    public String toString() { return klass.name + " instance"; }
}
```

### LoxFunction.java

```java
class LoxFunction implements LoxCallable {
    private final Stmt.Function declaration;
    private final Environment closure;
    private final boolean isInitializer;

    LoxFunction(Stmt.Function declaration, Environment closure,
                boolean isInitializer) {
        this.declaration = declaration;
        this.closure = closure;
        this.isInitializer = isInitializer;
    }

    LoxFunction bind(LoxInstance instance) {
        Environment environment = new Environment(closure);
        environment.define("this", instance);
        return new LoxFunction(declaration, environment, isInitializer);
    }

    @Override
    public int arity() { return declaration.params.size(); }

    @Override
    public Object call(Interpreter interpreter, List<Object> arguments) {
        Environment environment = new Environment(closure);
        for (int i = 0; i < declaration.params.size(); i++) {
            environment.define(declaration.params.get(i).lexeme, arguments.get(i));
        }
        try {
            interpreter.executeBlock(declaration.body, environment);
        } catch (Return returnValue) {
            if (isInitializer) return closure.getAt(0, "this");
            return returnValue.value;
        }
        if (isInitializer) return closure.getAt(0, "this");
        return null;
    }

    @Override
    public String toString() { return "<fn " + declaration.name.lexeme + ">"; }
}
```

### Interpreter.java — changed visitors

```java
@Override
public Void visitClassStmt(Stmt.Class stmt) {
    environment.define(stmt.name.lexeme, null);
    Map<String, LoxFunction> methods = new HashMap<>();
    for (Stmt.Function method : stmt.methods) {
        LoxFunction function = new LoxFunction(method, environment,
                method.name.lexeme.equals("init"));
        methods.put(method.name.lexeme, function);
    }
    LoxClass klass = new LoxClass(stmt.name.lexeme, methods);
    environment.assign(stmt.name, klass);
    return null;
}

@Override
public Void visitFunctionStmt(Stmt.Function stmt) {
    LoxFunction function = new LoxFunction(stmt, environment, false);
    environment.define(stmt.name.lexeme, function);
    return null;
}

@Override
public Object visitGetExpr(Expr.Get expr) {
    Object object = evaluate(expr.object);
    if (object instanceof LoxInstance) {
        return ((LoxInstance) object).get(expr.name);
    }
    throw new RuntimeError(expr.name, "Only instances have properties.");
}

@Override
public Object visitSetExpr(Expr.Set expr) {
    Object object = evaluate(expr.object);
    if (!(object instanceof LoxInstance)) {
        throw new RuntimeError(expr.name, "Only instances have fields.");
    }
    Object value = evaluate(expr.value);
    ((LoxInstance) object).set(expr.name, value);
    return value;
}

@Override
public Object visitThisExpr(Expr.This expr) {
    return lookUpVariable(expr.keyword, expr);
}
```

## 5. Resolver and parser reference

### Resolver.java

```java
private enum FunctionType { NONE, FUNCTION, INITIALIZER, METHOD }
private enum ClassType { NONE, CLASS }
private ClassType currentClass = ClassType.NONE;
// Existing currentFunction field and resolveFunction() remain.

@Override
public Void visitClassStmt(Stmt.Class stmt) {
    ClassType enclosingClass = currentClass;
    currentClass = ClassType.CLASS;
    declare(stmt.name);
    define(stmt.name);
    beginScope();
    scopes.peek().put("this", true);
    for (Stmt.Function method : stmt.methods) {
        FunctionType declaration = FunctionType.METHOD;
        if (method.name.lexeme.equals("init")) {
            declaration = FunctionType.INITIALIZER;
        }
        resolveFunction(method, declaration);
    }
    endScope();
    currentClass = enclosingClass;
    return null;
}

@Override
public Void visitGetExpr(Expr.Get expr) {
    resolve(expr.object);
    return null;
}

@Override
public Void visitSetExpr(Expr.Set expr) {
    resolve(expr.value);
    resolve(expr.object);
    return null;
}

@Override
public Void visitThisExpr(Expr.This expr) {
    if (currentClass == ClassType.NONE) {
        Lox.error(expr.keyword, "Can't use 'this' outside of a class.");
        return null;
    }
    resolveLocal(expr, expr.keyword);
    return null;
}

@Override
public Void visitReturnStmt(Stmt.Return stmt) {
    if (currentFunction == FunctionType.NONE) {
        Lox.error(stmt.keyword, "Can't return from top-level code.");
    }
    if (stmt.value != null) {
        if (currentFunction == FunctionType.INITIALIZER) {
            Lox.error(stmt.keyword, "Can't return a value from an initializer.");
        }
        resolve(stmt.value);
    }
    return null;
}
```

The existing `resolveFunction()` saves/restores `currentFunction`, begins a scope, declares and defines parameters, resolves the body, then ends the scope. This is why nested functions within initializers may return values normally, and why the implicit `this` scope must sit outside the method scope.

### Parser.java

```java
// In declaration(), before other declaration checks:
if (match(CLASS)) return classDeclaration();

private Stmt classDeclaration() {
    Token name = consume(IDENTIFIER, "Expect class name.");
    consume(LEFT_BRACE, "Expect '{' before class body.");
    List<Stmt.Function> methods = new ArrayList<>();
    while (!check(RIGHT_BRACE) && !isAtEnd()) {
        methods.add(function("method"));
    }
    consume(RIGHT_BRACE, "Expect '}' after class body.");
    return new Stmt.Class(name, methods);
}

private Expr call() {
    Expr expr = primary();
    while (true) {
        if (match(LEFT_PAREN)) {
            expr = finishCall(expr);
        } else if (match(DOT)) {
            Token name = consume(IDENTIFIER, "Expect property name after '.'.");
            expr = new Expr.Get(expr, name);
        } else {
            break;
        }
    }
    return expr;
}

// Inside assignment(), after handling Expr.Variable:
else if (expr instanceof Expr.Get) {
    Expr.Get get = (Expr.Get) expr;
    return new Expr.Set(get.object, get.name, value);
}

// In primary():
if (match(THIS)) return new Expr.This(previous());
```

The assignment excerpt assumes the RHS was parsed recursively via `assignment()` and the existing invalid assignment-target check remains in place. The parser never creates runtime instances or functions.

### GenerateAst.java

New statement definition:

```text
Class : Token name, List<Stmt.Function> methods
```

New expression definitions:

```text
Get  : Expr object, Token name
Set  : Expr object, Token name, Expr value
This : Token keyword
```

Regenerate `Stmt.java` and `Expr.java`. If your implementation has additional visitor implementations, update them as necessary.

## 6. Trace an entire program

```lox
class Student {
    init(name, age) {
        this.name = name;
        this.age = age;
    }
    introduce() {
        print this.name;
    }
}
var s = Student("Selith", 21);
var f = s.introduce;
f();
```

| Step | What happens internally |
|---:|---|
| 1 | Scanner produces tokens. Parser builds `Stmt.Class` with two `Stmt.Function` nodes, then variable declarations and a call. |
| 2 | Resolver declares Student, opens implicit `this` scope, resolves init as INITIALIZER and introduce as METHOD. In init, RHS `name`/`age` at distance 0, `this` at distance 1. |
| 3 | Interpreter creates `LoxClass` with original `init` (flag true) and `introduce` (flag false) functions; both capture the original environment. |
| 4 | `Student("Selith", 21)` evaluates class and arguments; `arity()` returns 2 via initializer. |
| 5 | `LoxClass.call()` allocates an empty instance. |
| 6 | `initializer.bind(instance)` creates middle environment with `this` pointing to that instance. |
| 7 | Initializer call creates call environment with `name` and `age` arguments. |
| 8 | Set expressions retrieve the instance and parameter values; write fields to instance map. |
| 9 | Initializer returns its bound instance; class call returns the newly allocated instance; variable `s` stores it. |
| 10 | `s.introduce` finds no field by that name, finds class method, binds it to s, returns new function. `f` stores it. |
| 11 | `f()` creates another call environment; `this` resolves to s; `get("name")` returns Selith; print executes. |

Output: `Selith`.

## 7. Questions I asked while implementing

These capture the actual questions from the study conversation (wording lightly cleaned for readability), including the planning questions, plus one related recap question about the two initializer flags. The answers below are designed for future review rather than reproducing the entire conversation.

**Q: What will I be dealing with in Chapter 12? How much understanding and coding does each section require?**

Classes and callable class objects, instance fields, methods, bound methods, constructors. Section 12.4 is coding-heavy; 12.6 is concept-heavy. The chapter is 45 PDF pages including optional material. Earlier estimate: 4–6 productive hours, subjective. See the table in Section 2.

**Q: Is it okay to work continuously up to 12.4 or 12.5?**

Yes. 12.4 leaves instances with independent state; 12.5 adds callable methods, a natural milestone before binding `this`. Earlier plan estimated roughly two hours through 12.4 or 2h40m through 12.5, excluding breaks. Those were planning estimates, not logged completion times.

**Q: What are we doing in 12.4?**

Giving instances a HashMap of fields, plus Get and Set expressions. Parsing, resolving and evaluating them is most of the work. Property names are dynamically looked up and do not get lexical distances.

**Q: Explain 12.5, the chapter of death.**

Classes get a method map, and instance property lookup falls back to that map. `s.m()` is simply `Call(Get(s,m))`. Existing function resolution and invocation do the work. No new call AST needed. Fields take precedence.

**Q: Explain 12.6, the legendary chapter of fire.**

A method needs to remember the receiver even when extracted into a variable. Make an extra environment with `this` and capture it in a new function. Mirror the extra runtime environment with a static resolver scope. See Section 3.

**Q: So we make a middle environment to store the instances? What if there are multiple instances? Do we store all instances in the same environment or multiple environments?**

Multiple environments: each class-method retrieval creates its own binding environment containing ONE receiver reference under the key `this`. Two retrievals from the same instance still create two environments. Instance creation alone does not need a binding environment, but invoking an initializer during construction does. Copying an already bound callable does not bind again. See Section 3.4.

**Q: `.enclosing` — does this represent the parent environment? What IS a closure?**

Yes. `Environment.enclosing` is the parent lexical environment link. A closure is the function plus its captured lexical environment; `LoxFunction.closure` is the Java reference to that environment. The function can retain access to its enclosing variables after the declaring scope has returned. The environment is shared by reference, not snapshotted. See Section 3.1–3.2.

**Q: Explain 12.7, the last one.**

Allocate instance, find `init`, bind receiver, forward arguments, return instance. The class's arity equals the initializer's arity. Direct initializer calls return the same receiver. The resolver forbids explicit return values while the runtime handles both fallthrough and bare return by returning `this`.

**Q: What the fuck does this loop do?**

```java
for (Stmt.Function method : stmt.methods) {
    LoxFunction function = new LoxFunction(
        method,
        environment,
        method.name.lexeme.equals("init")
    );
    methods.put(method.name.lexeme, function);
}
```

The parser supplied `stmt.methods`, a list of AST declarations. The interpreter visits the class declaration and loops through this list. Each iteration creates a callable runtime function from the declaration, captures the current lexical environment, and records whether the method name is exactly `init`. Then it registers the callable in the class method map using the name string as key.

`method.name` is a Token; `method.name.lexeme` is the actual source name string; `.equals("init")` compares strings and produces a boolean. It is equivalent to:

```java
boolean isInitializer = method.name.lexeme.equals("init");
LoxFunction function = new LoxFunction(method, environment, isInitializer);
```

| Iteration (example) | Name | Flag | Entry added |
|---|---|---|---|
| 1 | init | true | init -> LoxFunction |
| 2 | study | false | study -> LoxFunction |
| 3 | sleep | false | sleep -> LoxFunction |

No method body executes and no receiver is bound at this stage. All these original methods capture the declaration environment. Binding occurs later. The new boolean is needed because an ordinary function can also be named `init`, but must not be treated as a constructor.

**Q: Why do we have both `FunctionType.INITIALIZER` and `isInitializer`?**

The former is static resolver context: is a return statement legal here? The latter is runtime callable metadata: what value should this call return? Preserve both mechanisms. The runtime flag travels with the function even if stored elsewhere.

**Q: What about Chapter 13?**

Inheritance extends `LoxClass` with a superclass reference, extends `findMethod` to search parents, and adds `super` with another lexical binding. The earlier estimate was 2–3 hours. Chapter 12's closure and resolver invariants are the foundation for that next chapter.

## 8. Regression tests and debugging

Run each fenced Lox snippet independently (or rename classes/variables between tests). They are expected outcomes under standard Chapter 12 Lox semantics; not claims that SeLang has passed them. Error wording may vary in your project.

### Test A — Fields, identity and nil

```lox
class Box {}
var a = Box();
var b = Box();
a.x = 10;
b.x = 20;
a.empty = nil;
print a.x; // 10
print b.x; // 20
print a.empty; // nil
print a.x = 30; // 30
```

### Test B — Method, parameters and field shadowing

```lox
class Calculator {
    add(a, b) { return a + b; }
}
var c = Calculator();
print c.add(2, 3); // 5
var f = c.add;
print f(4, 5); // 9
c.add = nil;
print c.add; // nil, not a method
```

### Test C — Multiple receivers, extraction, mutation and reassignment

```lox
class Student {
    init(name) { this.name = name; }
    introduce() { print this.name; }
}
var a = Student("A");
var b = Student("B");
var f = a.introduce;
var g = b.introduce;
f(); // A
g(); // B
b.introduce = f;
b.introduce(); // A
a.name = "Updated";
f(); // Updated
a = Student("New");
f(); // Updated
```

### Test D — Captured local and nested callback

```lox
fun makeClass() {
    var subject = "CS";
    class Student {
        callback() {
            fun inner() {
                print subject;
                print this.name;
            }
            return inner;
        }
    }
    return Student;
}
var Student = makeClass();
var s = Student();
s.name = "Selith";
var f = s.callback();
f(); // CS, then Selith
```

### Test E — Constructor identity and direct init

```lox
class Student {
    init(name) { this.name = name; }
}
var s = Student("A");
print s.name; // A
print s.init("B") == s; // true
print s.name; // B
var f = s.init;
print f("C") == s; // true
print s.name; // C
```

### Test F — Bare return and ordinary function named init

```lox
class Box {
    init() {
        this.x = 1;
        return;
        this.x = 2;
    }
}
var b = Box();
print b.init() == b; // true
print b.x; // 1
fun init() { return 99; }
print init(); // 99
```

### Test G — Negative cases (separate scripts)

| Code | Expected failure |
|---|---|
| `class A {} var a = A(); print a.missing;` | Runtime: undefined property |
| `print 123.x;` | Runtime: only instances have properties |
| `var n = 123; n.x = 4;` | Runtime: only instances have fields |
| `class A {} A(1);` | Runtime: wrong argument count |
| `class A { init(x) {} } A();` | Runtime: wrong argument count |
| `print this;` | Static: this outside class |
| `fun f() { print this; }` | Static: this outside class |
| `class A { init() { return 10; } }` | Static: cannot return value from initializer |
| `class A { init() { return nil; } }` | Same static error |
| `class A { init() { return this; } }` | Same static error |
| `class A { m() {} } var a = A(); a.m = 3; a.m();` | Runtime: cannot call a number |

### Debugging map

| Symptom | First things to inspect |
|---|---|
| Parser rejects class or method | `declaration()`, `classDeclaration()`, existing `function("method")` |
| `a.b()` fails to parse | DOT branch in `call()`, loop repeats for parentheses |
| `a.b = 5` invalid assignment | Get-to-Set transformation in `assignment()` |
| Instances share field values | Is fields map accidentally static or stored in LoxClass? |
| Reading nil causes undefined property | Use containsKey, not get != null |
| All methods undefined | Inspect method registration and findMethod |
| Extracted methods use wrong receiver | New environment and new LoxFunction per binding; don't mutate original |
| `this` null or wrong local distance | Resolver implicit scope and runtime binding environment must match; inspect locals distances |
| Callback cannot see outer variables | Ensure closure captured at declaration, not call; preserve enclosing chain in bind |
| Class always expects zero arguments | LoxClass.arity() must delegate to init |
| Initializer returns nil directly | Preserve isInitializer in bind; handle BOTH call exit paths |
| Ordinary function named init behaves like constructor | visitFunctionStmt must pass false |
| `return;` rejected in init | Only reject when stmt.value is non-null AST node |
| Nested class/function corrupts resolver state | Save and restore currentClass/currentFunction |

## 9. Before moving to Chapter 13

Review checklist for future me:

- [ ] Explain the difference between a class object, instance, function AST and callable runtime object.
- [ ] Draw the two maps: class methods vs instance fields.
- [ ] Explain why method calls don't require a separate AST node.
- [ ] Draw the chain from call environment to binding environment to original lexical environment.
- [ ] Explain `enclosing`, `closure`, and why binding creates a new function.
- [ ] Explain how the resolver's fake `this` scope corresponds to actual runtime environments.
- [ ] Explain why `closure.getAt(0, "this")` is zero.
- [ ] Explain the initializer flag and why bare return is legal but return nil is not.
- [ ] Run the regression tests above.
- [ ] Check the repository's Chapter 12 commit / diff and adapt notes if SeLang diverges from Lox.

The book's optional challenges explore static/class methods, getter-like properties and the trade-offs of field encapsulation. The closing design note contrasts classes with prototypes. These are optional extensions, not required pieces of the implementation documented here.

**Next chapter:** inheritance changes class lookup and introduces `super`. Do not confuse the runtime receiver (`this`) with the lexically determined superclass (`super`). Preserve the original environment-chain invariants.

**Final takeaway:** Chapter 12 is not a separate object-oriented engine bolted onto the interpreter. It builds OOP by combining callable classes, two kinds of maps, ordinary function calls and closures, and a resolver that mirrors the runtime scope structure. Once those pieces make sense, the chapter becomes surprisingly small conceptually.
