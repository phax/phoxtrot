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

import java.io.StringWriter;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTransformRequest;

/**
 * The comparison through the API of phoxtrot: the document is parsed once, every run transforms
 * it and writes the principal result to a {@link StringWriter}, as the adapters of the other
 * processors do: where the output definition allows it, the result is serialised while it is built
 * (unlike {@link XsltWorkload}, which builds the result tree first).
 *
 * @author Philip Helger
 */
@Immutable
public final class PhoxtrotCompareAdapter implements ICompareAdapter
{
  /** Called by reflection. */
  public PhoxtrotCompareAdapter ()
  {}

  @NonNull
  public IRun prepare (@NonNull final TransformInput aInput) throws Exception
  {
    final IXdmNode aDoc = BenchData.parse (aInput.document (), aInput.systemID ());
    final XsltExecutable aExecutable = XsltCompiler.compile (aInput.stylesheet (), new XsltCompileOptions ());
    return () -> {
      // No instruction limit: the default limit would stop large sizes
      final XsltTransformRequest aRequest = new XsltTransformRequest ().setGlobalContextItem (aDoc)
                                                                       .setMaxSteps (Long.MAX_VALUE);
      final StringWriter aSW = new StringWriter ();
      aExecutable.transform (aRequest, aSW);
      return aSW.toString ();
    };
  }
}
