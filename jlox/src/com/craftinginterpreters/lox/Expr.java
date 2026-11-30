package com.craftinginterpreters.lox;

abstract class Expr {
  interface Visitor<R> {
    // Lets visitors handle an assignment expression.
    R visitAssignExpr(Assign expr);
    R visitBinaryExpr(Binary expr);
    R visitGroupingExpr(Grouping expr);
    R visitLiteralExpr(Literal expr);
    R visitUnaryExpr(Unary expr);
    // Lets visitors handle a variable reference by its name token.
    R visitVariableExpr(Variable expr);
  }

  // Represents a write to a named variable using a value expression.
  static class Assign extends Expr {
    // Stores the target name and the expression for the new value.
    Assign(Token name, Expr value) {
      this.name = name;
      this.value = value;
    }

    // Dispatches this expression to the visitor's assignment handler.
    @Override
    <R> R accept(Visitor<R> visitor) {
      return visitor.visitAssignExpr(this);
    }

    final Token name;
    final Expr value;
  }

  static class Binary extends Expr {
    Binary(Expr left, Token operator, Expr right) {
      this.left = left;
      this.operator = operator;
      this.right = right;
    }

    @Override
    <R> R accept(Visitor<R> visitor) {
      return visitor.visitBinaryExpr(this);
    }

    final Expr left;
    final Token operator;
    final Expr right;
  }

  static class Grouping extends Expr {
    Grouping(Expr expression) {
      this.expression = expression;
    }

    @Override
    <R> R accept(Visitor<R> visitor) {
      return visitor.visitGroupingExpr(this);
    }

    final Expr expression;
  }

  static class Literal extends Expr {
    Literal(Object value) {
      this.value = value;
    }

    @Override
    <R> R accept(Visitor<R> visitor) {
      return visitor.visitLiteralExpr(this);
    }

    final Object value;
  }

  static class Unary extends Expr {
    Unary(Token operator, Expr right) {
      this.operator = operator;
      this.right = right;
    }

    @Override
    <R> R accept(Visitor<R> visitor) {
      return visitor.visitUnaryExpr(this);
    }

    final Token operator;
    final Expr right;
  }

  // Represents an expression that reads a named variable.
  static class Variable extends Expr {
    // Stores the identifier token for the variable reference.
    Variable(Token name) {
      this.name = name;
    }

    // Dispatches this expression to the visitor's variable handler.
    @Override
    <R> R accept(Visitor<R> visitor) {
      return visitor.visitVariableExpr(this);
    }

    // Keeps the name token available to the parser's consumers.
    final Token name;
  }

  abstract <R> R accept(Visitor<R> visitor);
}
