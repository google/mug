package com.google.mu.errorprone.testdata;

import com.google.mu.annotations.ParametersMustMatchByName;

/**
 * Compiled without {@code -parameters}, so the parameter names of this abstract method aren't
 * available to tests that use it from the class path.
 */
@ParametersMustMatchByName
public interface CompiledShape {
  void resize(int width, int height);
}
