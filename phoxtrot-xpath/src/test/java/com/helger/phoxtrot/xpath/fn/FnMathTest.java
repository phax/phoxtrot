/*
 * Copyright (C) 2026 Philip Helger (www.helger.com)
 * philip[at]helger[dot]com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.helger.phoxtrot.xpath.fn;

import static com.helger.phoxtrot.xpath.fn.FnTestHelper.assertTyped;
import static com.helger.phoxtrot.xpath.fn.FnTestHelper.assertXPathError;
import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Random;

import org.junit.Test;

/**
 * Test class for class {@link FnMath}.
 *
 * @author Philip Helger
 */
public final class FnMathTest
{
  @Test
  public void testBasics ()
  {
    assertTyped ("double:3.141592653589793", "math:pi()");
    assertTyped ("", "math:exp(())");
    assertTyped ("double:1", "math:exp(0)");
    assertTyped ("double:23.140692632779267", "math:exp(math:pi())");
    assertTyped ("double:1.0E-10", "math:exp10(-10)");
    assertTyped ("double:-INF", "math:log(0)");
    assertTyped ("double:NaN", "math:log(-1)");
    assertTyped ("double:3", "math:log10(1e3)");
    assertTyped ("double:-0", "math:sqrt(-0.0e0)");
    assertTyped ("double:NaN", "math:sqrt(-1)");
    assertTyped ("double:0", "math:sin(0)");
    assertTyped ("double:1", "math:cos(0)");
    assertTyped ("double:NaN", "math:asin(2)");
    assertTyped ("double:3.141592653589793", "math:acos(-1)");
    assertTyped ("double:0.7853981633974483", "math:atan(1)");
    assertTyped ("double:-3.141592653589793", "math:atan2(-0.0e0, -1)");
    assertXPathError ("XPTY0004", "math:atan2((), 1)");
  }

  @Test
  public void testPow ()
  {
    assertTyped ("", "math:pow((), 93.7)");
    assertTyped ("double:8", "math:pow(2, 3)");
    assertTyped ("double:-8", "math:pow(-2, 3)");
    assertTyped ("double:0.125", "math:pow(2, -3)");
    assertTyped ("double:INF", "math:pow(0, -3)");
    assertTyped ("double:-INF", "math:pow(-0e0, -3)");
    assertTyped ("double:1", "math:pow(xs:double('NaN'), 0)");
    assertTyped ("double:1", "math:pow(1, xs:double('NaN'))");
    assertTyped ("double:1", "math:pow(-1, xs:double('INF'))");
    assertTyped ("double:1", "math:pow(-1, xs:double('-INF'))");
    assertTyped ("double:NaN", "math:pow(-2.5e0, 2.00000001e0)");
    assertTyped ("double:0", "math:pow(0.5, xs:double('INF'))");
    assertEquals (1.0, FnMath.pow (1, Double.POSITIVE_INFINITY), 0);
  }

  /**
   * math:pow with an integral exponent is the correctly rounded exact power (F&amp;O 3.1 section
   * 4.8: IEEE 754-2008 section 9), so <code>math:pow(10, -5) eq 1e-5</code>. Ported from go-xslt
   * (TestPowMatchesExact, v0.5.2), Apache 2.0.
   */
  @Test
  public void testPowMatchesExact ()
  {
    assertTyped ("boolean:true", "math:pow(10, -5) eq 1e-5");
    final Random aRandom = new Random (1);
    for (int i = 0; i < 10000; i++)
    {
      final double x = (i % 2) == 0 ? aRandom.nextInt (2000) / 100.0 : aRandom.nextDouble () * 20;
      final int n = 1 + aRandom.nextInt (40);
      final BigDecimal aExact = new BigDecimal (x).pow (n);
      assertEquals ("pow(" + x + ", " + n + ")", aExact.doubleValue (), FnMath.pow (x, n), 0);
      if (aExact.signum () != 0)
        assertEquals ("pow(" + x + ", -" + n + ")",
                      BigDecimal.ONE.divide (aExact, new MathContext (120)).doubleValue (),
                      FnMath.pow (x, -n),
                      0);
    }
    for (int n = -323; n <= 308; n++)
      assertEquals ("pow(10, " + n + ")", new BigDecimal ("1e" + n).doubleValue (), FnMath.pow (10, n), 0);
  }
}
