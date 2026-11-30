package com.craftinginterpreters.lox;

abstract class Stmt {
  interface Visitor<R> {
    R visitExpressionStmt(Expression stmt);
    R visitPrintStmt(Print stmt);
    // Lets visitors handle a variable declaration.
    R visitVarStmt(Var stmt);
  }

  static class Expression extends Stmt {
    Expression(Expr expression) {
      this.expression = expression;
    }

    @Override
    <R> R accept(Visitor<R> visitor) {
      return visitor.visitExpressionStmt(this);
    }

    final Expr expression;
  }

  static class Print extends Stmt {
    Print(Expr expression) {
      this.expression = expression;
    }

    @Override
    <R> R accept(Visitor<R> visitor) {
      return visitor.visitPrintStmt(this);
    }

    final Expr expression;
  }

  // Represents a variable declaration with an optional initializer.
  static class Var extends Stmt {
    // Stores the declared name and its initializer, when present.
    Var(Token name, Expr initializer) {
      this.name = name;
      this.initializer = initializer;
    }

    // Dispatches this declaration to the visitor's variable handler.
    @Override
    <R> R accept(Visitor<R> visitor) {
      return visitor.visitVarStmt(this);
    }

    // Keeps the declaration data available to statement visitors.
    final Token name;
    final Expr initializer;
  }

  abstract <R> R accept(Visitor<R> visitor);
}
