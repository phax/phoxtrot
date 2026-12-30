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
package com.helger.phoxtrot.xslt.runtime;

import java.math.BigDecimal;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.serialize.SerializationParams;

/**
 * Serialization errors of the XSLT output definition that the serializer does
 * not detect itself (a port of go-xslt's checkSerializationErrors): SESU0013
 * for the html method. SEPM0004, the doctype-public check (SEPM0016) and the
 * html content checks (SERE0014, SERE0015) are done by the serializer
 * ({@link com.helger.phoxtrot.xpath.serialize.XdmSerializer}), so that
 * fn:serialize and the drained output have them too.
 *
 * @author Philip Helger
 */
@Immutable
public final class SerializationChecks
{
  @PresentForCodeCoverage
  private static final SerializationChecks INSTANCE = new SerializationChecks ();

  private SerializationChecks ()
  {}

  /**
   * Check the serialisation parameters before the result is serialised: the
   * html method with a version that is not a decimal number of at least 1.0
   * is SESU0013. The content checks of the html method (SERE0014, SERE0015)
   * are done by the serializer while it writes, also on the drained path.
   *
   * @param aParams
   *        The effective parameters.
   * @throws XPathException
   *         with the serialization error code
   */
  public static void check (@NonNull final SerializationParams aParams)
  {
    final String sMethod = aParams.getMethod ();
    final boolean bHtml = SerializationParams.METHOD_HTML.equals (sMethod);
    if (bHtml && aParams.getVersion () != null)
    {
      boolean bOk;
      try
      {
        bOk = new BigDecimal (aParams.getVersion ().trim ()).compareTo (BigDecimal.ONE) >= 0;
      }
      catch (final NumberFormatException ex)
      {
        bOk = false;
      }
      if (!bOk)
        throw new XPathException ("SESU0013", "Unsupported HTML version '" + aParams.getVersion () + "'");
    }
  }

}
