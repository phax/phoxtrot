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

import java.util.Map;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.base.id.IHasID;
import com.helger.base.lang.EnumHelper;
import com.helger.phoxtrot.xdm.CPhoxtrotVersion;
import com.helger.phoxtrot.xslt.jaxp.PhoxtrotTransformerFactory;

/**
 * The XSLT processors of the comparison ({@link CompareWorkload}). phoxtrot is always on the class
 * path; the others only with the Maven profile of the same name (Saxon-HE 12 and 13 cannot share a
 * class path). The adapters of the native APIs are created by their class name, so this class
 * compiles without them.
 *
 * @author Philip Helger
 */
public enum ECompareProcessor implements IHasID <String>
{
  /** phoxtrot of this checkout (the engine jars in the local Maven repository). */
  PHOXTROT ("phoxtrot", PhoxtrotTransformerFactory.class.getName (), "PhoxtrotCompareAdapter", null),
  /** Saxon-HE 12 (profile <code>saxon12</code>). */
  SAXON_12 ("saxon12", "net.sf.saxon.TransformerFactoryImpl", "SaxonCompareAdapter", "12."),
  /** Saxon-HE 13 (profile <code>saxon13</code>). */
  SAXON_13 ("saxon13", "net.sf.saxon.TransformerFactoryImpl", "SaxonCompareAdapter", "13."),
  /** Dagný (profile <code>dagny</code>, Java 25). */
  DAGNY ("dagny", "de.lyca.dagny.jaxp.DagnyTransformerFactory", "DagnyCompareAdapter", null);

  /** The system property that selects the processor of the <code>compare</code> group of {@link MainProfile}. */
  public static final String SYSTEM_PROPERTY = "phoxtrot.bench.processor";

  private final String m_sID;
  private final String m_sFactoryClass;
  private final String m_sNativeAdapterClass;
  private final String m_sVersionPrefix;

  ECompareProcessor (@NonNull final String sID,
                     @NonNull final String sFactoryClass,
                     @NonNull final String sNativeAdapterClass,
                     @Nullable final String sVersionPrefix)
  {
    m_sID = sID;
    m_sFactoryClass = sFactoryClass;
    m_sNativeAdapterClass = ECompareProcessor.class.getPackageName () + "." + sNativeAdapterClass;
    m_sVersionPrefix = sVersionPrefix;
  }

  @NonNull
  public String getID ()
  {
    return m_sID;
  }

  /**
   * @return The version of the processor on the class path. Never <code>null</code>.
   * @throws IllegalStateException
   *         if the processor is not on the class path or has another major version than this
   *         entry
   */
  @NonNull
  public String getCheckedVersion ()
  {
    final String ret;
    try
    {
      switch (this)
      {
        case PHOXTROT:
          ret = CPhoxtrotVersion.BUILD_VERSION;
          break;
        case SAXON_12:
        case SAXON_13:
          ret = (String) Class.forName ("net.sf.saxon.Version").getMethod ("getProductVersion").invoke (null);
          break;
        case DAGNY:
        {
          // From the Implementation-Version of the jar manifest
          final Package aPackage = Class.forName (m_sFactoryClass).getPackage ();
          final String sVersion = aPackage.getImplementationVersion ();
          ret = sVersion != null ? sVersion : "unknown";
          break;
        }
        default:
          throw new IllegalStateException ("Unknown processor " + this);
      }
    }
    catch (final ReflectiveOperationException ex)
    {
      throw new IllegalStateException ("Processor '" + m_sID + "' is not on the class path: build with -P" + m_sID, ex);
    }
    if (m_sVersionPrefix != null && !ret.startsWith (m_sVersionPrefix))
      throw new IllegalStateException ("Processor '" + m_sID + "' expected, but version " + ret + " is on the class path");
    return ret;
  }

  /**
   * @param eApi
   *        The API to use.
   * @return A new adapter for this processor and API. Never <code>null</code>.
   * @throws Exception
   *         if the processor is not on the class path
   */
  @NonNull
  public ICompareAdapter createAdapter (@NonNull final ECompareApi eApi) throws Exception
  {
    getCheckedVersion ();
    if (eApi == ECompareApi.JAXP)
    {
      // phoxtrot stops a transformation after 20,000,000 instructions by default; the others have
      // no such limit
      final Map <String, Object> aAttributes = this == PHOXTROT ? Map.of (PhoxtrotTransformerFactory.ATTR_MAX_STEPS,
                                                                          Long.valueOf (Long.MAX_VALUE))
                                                                : Map.of ();
      return new JaxpCompareAdapter (m_sFactoryClass, aAttributes);
    }
    return (ICompareAdapter) Class.forName (m_sNativeAdapterClass).getDeclaredConstructor ().newInstance ();
  }

  @Nullable
  public static ECompareProcessor getFromIDOrNull (@Nullable final String sID)
  {
    return EnumHelper.getFromIDOrNull (ECompareProcessor.class, sID);
  }
}
