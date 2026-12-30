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
package com.helger.phoxtrot.xpath.bench;

/**
 * Prints the version of a processor of the comparison that is on the class path, for
 * <code>compare-processors.sh</code>. Argument: the processor ID ({@link ECompareProcessor}).
 *
 * @author Philip Helger
 */
public final class MainCompareVersion
{
  private MainCompareVersion ()
  {}

  public static void main (final String [] aArgs)
  {
    if (aArgs.length != 1)
    {
      System.err.println ("Usage: MainCompareVersion <processor>");
      System.exit (2);
    }
    final ECompareProcessor eProcessor = ECompareProcessor.getFromIDOrNull (aArgs[0]);
    if (eProcessor == null)
      throw new IllegalArgumentException ("Unknown processor '" + aArgs[0] + "'");
    System.out.println (eProcessor.getCheckedVersion ());
  }
}
