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

import java.util.List;
import java.util.regex.Pattern;

import org.jspecify.annotations.NonNull;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;

/**
 * One XSLT workload of {@link EXsltCase} or of the Schematron group, run by one processor of
 * {@link ECompareProcessor} through one {@link ECompareApi}. Measured: one transformation with the
 * serialisation into a string, for JAXP also parsing the document; not measured: compiling, and for
 * the native APIs parsing. The result is checked as in the phoxtrot workloads, after replacing the
 * serialisation variants that the specifications leave to the processor by the form phoxtrot writes
 * ({@link #getNormalizedOutput(String)}).
 *
 * @author Philip Helger
 */
public final class CompareWorkload implements IWorkload
{
  /** The XSLT cases of the comparison: those of {@link XsltBenchmark}. */
  public static final List <String> XSLT_CASES = List.of ("identity",
                                                          "identity-rule",
                                                          "dispatch",
                                                          "keys",
                                                          "muenchian",
                                                          "grouping",
                                                          "sort",
                                                          "iterate",
                                                          "recursion",
                                                          "serialize-xml",
                                                          "serialize-html",
                                                          "serialize-json");

  /** An empty element written with an end tag, in an XML output. */
  private static final Pattern EMPTY_ELEMENT = Pattern.compile ("<([A-Za-z_][-A-Za-z0-9_.:]*)((?:\\s[^<>]*)?)></\\1>");
  /** The HTML 5 document type declaration in any case, with the line break after it. */
  private static final Pattern HTML5_DOCTYPE = Pattern.compile ("^<!DOCTYPE html>\\r?\\n?", Pattern.CASE_INSENSITIVE);
  /** The encoding declaration of HTML 5 that Saxon 13 writes instead of the http-equiv form. */
  private static final String HTML5_META_CHARSET = "<meta charset=\"UTF-8\">";
  private static final String HTML_META_CONTENT_TYPE = "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\">";

  private final TransformInput m_aInput;
  private final ICompareAdapter.IRun m_aRun;

  /**
   * @param eProcessor
   *        The processor.
   * @param eApi
   *        The API.
   * @param sCase
   *        The ID of an XSLT case ({@link #XSLT_CASES}) or of a Schematron case.
   * @param nSize
   *        The number of invoice lines of the document.
   * @throws Exception
   *         if the processor is not on the class path or preparing fails
   */
  public CompareWorkload (@NonNull final ECompareProcessor eProcessor,
                          @NonNull final ECompareApi eApi,
                          @NonNull final String sCase,
                          final int nSize) throws Exception
  {
    m_aInput = createInput (sCase, nSize);
    m_aRun = eProcessor.createAdapter (eApi).prepare (m_aInput);
  }

  /**
   * @param sCase
   *        The ID of an XSLT case ({@link #XSLT_CASES}) or of a Schematron case.
   * @param nSize
   *        The number of invoice lines of the document.
   * @return The stylesheet, document and check of the case. Never <code>null</code>.
   * @throws Exception
   *         if the case is unknown or its stylesheet cannot be read
   */
  @NonNull
  public static TransformInput createInput (@NonNull final String sCase, final int nSize) throws Exception
  {
    if (XSLT_CASES.contains (sCase))
      return XsltWorkload.createInput (EXsltCase.getFromIDOrNull (sCase), nSize);
    if (SchematronValueWorkload.CASE.equals (sCase))
      return SchematronValueWorkload.createInput (nSize);
    return SchematronWorkload.createInput (sCase, nSize);
  }

  /**
   * @return The case IDs of the <code>compare</code> group of {@link MainProfile}: every case
   *         through both APIs, as <code>api:case</code>. Never <code>null</code>.
   */
  @NonNull
  public static ICommonsList <String> getAllCaseIDs ()
  {
    final ICommonsList <String> ret = new CommonsArrayList <> ();
    for (final ECompareApi eApi : ECompareApi.values ())
    {
      for (final String sCase : XSLT_CASES)
        ret.add (eApi.getID () + ":" + sCase);
      for (final String sCase : SchematronWorkload.getAllCaseIDs ())
        ret.add (eApi.getID () + ":" + sCase);
      ret.add (eApi.getID () + ":" + SchematronValueWorkload.CASE);
    }
    return ret;
  }

  /**
   * Create a workload of the <code>compare</code> group for the processor of the system property
   * {@link ECompareProcessor#SYSTEM_PROPERTY} (default <code>phoxtrot</code>).
   *
   * @param sCaseID
   *        <code>api:case</code>.
   * @param nSize
   *        The number of invoice lines.
   * @return The workload. Never <code>null</code>.
   * @throws Exception
   *         if preparing fails
   */
  @NonNull
  public static CompareWorkload createForProfile (@NonNull final String sCaseID, final int nSize) throws Exception
  {
    final String sProcessor = System.getProperty (ECompareProcessor.SYSTEM_PROPERTY, ECompareProcessor.PHOXTROT.getID ());
    final ECompareProcessor eProcessor = ECompareProcessor.getFromIDOrNull (sProcessor);
    if (eProcessor == null)
      throw new IllegalArgumentException ("Unknown processor '" + sProcessor + "'");
    final int nColon = sCaseID.indexOf (':');
    final ECompareApi eApi = nColon < 0 ? null : ECompareApi.getFromIDOrNull (sCaseID.substring (0, nColon));
    if (eApi == null)
      throw new IllegalArgumentException ("Case '" + sCaseID + "' is not of the form api:case");
    return new CompareWorkload (eProcessor, eApi, sCaseID.substring (nColon + 1), nSize);
  }

  /**
   * Replace the serialisation variants in which the processors of the comparison differ, all
   * allowed by the specifications, by the form phoxtrot writes: an empty element written with an
   * end tag (<code>&lt;a&gt;&lt;/a&gt;</code>, XML output only), the case of the HTML 5 document type
   * declaration and a line break after it, and <code>&lt;meta charset="UTF-8"&gt;</code> instead of
   * the <code>http-equiv</code> form. Content is never changed.
   *
   * @param sOutput
   *        The serialised result. May not be <code>null</code>.
   * @return The normalised result. Never <code>null</code>.
   */
  @NonNull
  public static String getNormalizedOutput (@NonNull final String sOutput)
  {
    if (sOutput.startsWith ("<?xml"))
      return EMPTY_ELEMENT.matcher (sOutput).replaceAll ("<$1$2/>");
    if (HTML5_DOCTYPE.matcher (sOutput).find ())
      return HTML5_DOCTYPE.matcher (sOutput)
                          .replaceFirst ("<!DOCTYPE html>")
                          .replace (HTML5_META_CHARSET, HTML_META_CONTENT_TYPE);
    return sOutput;
  }

  @NonNull
  public Object run () throws Exception
  {
    return m_aRun.run ();
  }

  public void verify (@NonNull final Object aResult)
  {
    m_aInput.verify (getNormalizedOutput ((String) aResult));
  }
}
