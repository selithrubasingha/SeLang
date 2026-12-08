package com.craftinginterpreters.lox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Stack;

// Walks the syntax tree to track lexical scopes before interpretation.
// Records lexical distances for local variable reads and assignments.
public class Resolver implements Expr.Visitor<Void> , Stmt.Visitor<Void>{

    private final Interpreter interpreter;
    private final Stack<Map<String , Boolean>> scopes = new Stack<>();
    // Tracks whether a return statement is currently inside a function body.
    private FunctionType currentFunction = FunctionType.NONE;


    // Keeps the interpreter that will receive resolved variable locations later.
    public Resolver(Interpreter interpreter) {
        this.interpreter = interpreter;
    }


    // Distinguishes top-level code, functions, initializers, and methods.
    private enum FunctionType {
        NONE ,
        FUNCTION,
        INITIALIZER,
        METHOD
    }

    // Distinguishes ordinary classes from subclasses to validate this and super.
    private enum ClassType {
        NONE ,
        CLASS ,
        SUBCLASS
    }

    private ClassType currentClass = ClassType.NONE;


    // Resolves the assigned value before locating the variable being written.
    @Override
    public Void visitAssignExpr(Expr.Assign expr) {
        resolve(expr.value);
        resolveLocal(expr, expr.name);
        return null;
    }

    // Resolves both operands of a binary expression.
    @Override
    public Void visitBinaryExpr(Expr.Binary expr) {
        resolve(expr.left);
        resolve(expr.right);
        return null;
    }

    // Resolves the callee and every argument expression.
    @Override
    public Void visitCallExpr(Expr.Call expr) {
        resolve(expr.callee);
        for (Expr argument : expr.arguments) {
            resolve(argument);
        }
        return null;
    }

    // Resolves the receiver expression; the property name is not a local variable.
    @Override
    public Void visitGetExpr(Expr.Get expr) {
        resolve(expr.object);
        return null;
    }

    // Resolves both the value and receiver used by a property write.
    @Override
    public Void visitSetExpr(Expr.Set expr) {
        resolve(expr.value);
        resolve(expr.object);

        return null;
    }

    // Records the lexical distance to super for the interpreter's environment lookup.
    @Override
    public Void visitSuperExpr(Expr.Super expr) {

        // Reject super before runtime lookup when no superclass binding can exist.
        if (currentClass == ClassType.NONE){
            Lox.error(expr.keyword , " Can't use 'super' outside of a class .");
        } else if (currentClass != ClassType.SUBCLASS) {
            Lox.error(expr.keyword , "Can't use 'super' in a class with no superclass. ");
        }

        resolveLocal(expr , expr.keyword);
        return null;
    }

    // Resolves this to the instance binding supplied by its enclosing class.
    @Override
    public Void visitThisExpr(Expr.This expr) {

        if (currentClass == ClassType.NONE) {
            Lox.error(expr.keyword , "Can't use 'this' outside of a class.");
            return null;
        }

        resolveLocal(expr , expr.keyword);
        return null;
    }

    // Resolves the expression inside parentheses.
    @Override
    public Void visitGroupingExpr(Expr.Grouping expr) {
        resolve(expr.expression);
        return null;
    }

    // Literals contain no names or child expressions to resolve.
    @Override
    public Void visitLiteralExpr(Expr.Literal expr) {
        return null;
    }

    // Resolves both operands even if runtime evaluation may short-circuit.
    @Override
    public Void visitLogicalExpr(Expr.Logical expr) {
        resolve(expr.left);
        resolve(expr.right);
        return null;
    }

    // Resolves the unary operand.
    @Override
    public Void visitUnaryExpr(Expr.Unary expr) {
        resolve(expr.right);
        return null;
    }

    // Rejects reading a local variable during its own initializer and records its scope.
    @Override
    public Void visitVariableExpr(Expr.Variable expr) {
        if (!scopes.isEmpty() &&
                scopes.peek().get(expr.name.lexeme) == Boolean.FALSE) {
            Lox.error(expr.name, "Can't read local variable in its own initializer.");
        }
        resolveLocal(expr, expr.name);
        return null;
    }

    // A block creates a scope for its declarations, then discards it on exit.
    @Override
    public Void visitBlockStmt(Stmt.Block stmt) {
        beginScope();
        resolve(stmt.statements);
        endScope();
        return null;
    }

    // Binds the class name and resolves every method as a function body.
    @Override
    public Void visitClassStmt(Stmt.Class stmt) {

        // Save the outer class context so nested declarations restore it afterward.
        ClassType enclosingClass = currentClass;
        currentClass = ClassType.CLASS;

        declare(stmt.name);
        define(stmt.name);

        if (stmt.superclass != null && stmt.name.lexeme.equals(stmt.superclass.name.lexeme)) {
            Lox.error(stmt.superclass.name, "A class can't inherit from itself.");
        }

        if (stmt.superclass != null){
            // Methods and their nested functions may use super only in a subclass.
            currentClass = ClassType.SUBCLASS;
            resolve(stmt.superclass);
        }

        // Match the runtime super environment outside the this and parameter scopes.
        if (stmt.superclass!= null){
            beginScope();
            scopes.peek().put("super" , true);

        }

        // A method's parameter scope is nested inside a scope containing this.
        beginScope();
        scopes.peek().put("this",true);

        // Each method gets its own parameter scope inside the class declaration.
        for (Stmt.Function method : stmt.methods) {
            FunctionType declaration = FunctionType.METHOD;
            // Only a method named init has initializer return rules.
            if (method.name.lexeme.equals("init")) {
                declaration = FunctionType.INITIALIZER;
            }
            resolveFunction(method, declaration);
        }

        endScope();

        // Discard the super scope only when this class declaration introduced one.
        if (stmt.superclass != null) endScope();

        currentClass = enclosingClass;
        return null;
    }

    // Removes the scope after all statements in its block have been resolved.
    private void endScope() {
       scopes.pop();
    }

    // Starts a scope to track names declared in the current block.
    private void beginScope() {
       scopes.push(new HashMap<String , Boolean>());
    }

    // Resolves each statement in a program or block in source order.
    void resolve(List<Stmt> statements) {

       for (Stmt statement : statements) {
           resolve(statement);
       }
    }

    // Resolves a function body while tracking its type and local parameter scope.
    private void resolveFunction(Stmt.Function function , FunctionType type ) {

        // Save the enclosing function so nested declarations do not change its return context.
        FunctionType enclosingFunction = currentFunction;
        currentFunction = type;

        beginScope();
        // Parameters are defined before the body so its statements can read them.
        for (Token param : function.params) {
            declare(param);
            define(param);
        }
        resolve(function.body);
        endScope();

        // Restore the surrounding context after resolving this function's body.
        currentFunction = enclosingFunction;
    }

    // Dispatches a statement to its resolver visitor.
    private void resolve(Stmt stmt){
        stmt.accept(this);
    }

    // Dispatches an expression to its resolver visitor.
    private void resolve(Expr expr){
        expr.accept(this);
    }

    // Resolves the expression evaluated by this statement.
    @Override
    public Void visitExpressionStmt(Stmt.Expression stmt) {
        resolve(stmt.expression);
        return null;
    }

    // Binds the function name early so its body can refer to itself recursively.
    @Override
    public Void visitFunctionStmt(Stmt.Function stmt) {
        declare(stmt.name);
        define(stmt.name);
        resolveFunction(stmt, FunctionType.FUNCTION);
        return null;
    }

    // Resolves the condition and both possible branches.
    @Override
    public Void visitIfStmt(Stmt.If stmt) {
        resolve(stmt.condition);
        resolve(stmt.thenBranch);
        if (stmt.elseBranch != null) resolve(stmt.elseBranch);
        return null;
    }

    // Resolves the expression printed by this statement.
    @Override
    public Void visitPrintStmt(Stmt.Print stmt) {
        resolve(stmt.expression);
        return null;
    }

    // Rejects invalid returns and resolves a return value when one is present.
    @Override
    public Void visitReturnStmt(Stmt.Return stmt) {

        if (currentFunction == FunctionType.NONE){
            Lox.error(stmt.keyword , "Can't return from top-level code. ");
        }
        if (stmt.value != null) {
            // Initializers may exit early but cannot replace their instance with a value.
            if (currentFunction == FunctionType.INITIALIZER) {
                Lox.error(stmt.keyword, "Can't return a value from an initializer.");
            }
            resolve(stmt.value);
        }
        return null;
    }

    // Marks the name unavailable during its initializer, then available afterward.
    @Override
    public Void visitVarStmt(Stmt.Var stmt) {

        declare(stmt.name);
        if (stmt.initializer != null) {
            resolve(stmt.initializer);
        }
        define(stmt.name);


        return null;
    }

    // Marks a local name as initialized; globals are left for runtime lookup.
    private void define(Token name) {

        if (scopes.isEmpty()) return ;

        scopes.peek().put(name.lexeme , true);
    }

    // Records how many enclosing scopes separate an expression from its local name.
    private void resolveLocal(Expr expr, Token name) {
        // Search from the innermost scope; an absent name remains a global lookup.
        for (int i = scopes.size() - 1; i >= 0; i--) {
            if (scopes.get(i).containsKey(name.lexeme)) {
                interpreter.resolve(expr, scopes.size() - 1 - i);
                return;
            }
        }
    }

    // Records a local name before resolving its initializer to detect self-reference later.
    private void declare(Token name) {
        if (scopes.isEmpty()) return;

        Map<String, Boolean> scope = scopes.peek();

        if (scope.containsKey(name.lexeme)){
            Lox.error(name , "Already a variable with this name in this scope. ");
        }

        scope.put(name.lexeme, false);
    }

    // Resolves the loop condition and body once during static analysis.
    @Override
    public Void visitWhileStmt(Stmt.While stmt) {
        resolve(stmt.condition);
        resolve(stmt.body);
        return null;
    }
}
