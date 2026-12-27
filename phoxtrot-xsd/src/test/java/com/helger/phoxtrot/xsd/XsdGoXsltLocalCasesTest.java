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
package com.helger.phoxtrot.xsd;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xpath.context.EXsdVersion;

/**
 * go-xslt's own XSD conformance cases (<code>test/conformance/localtests/xsd</code>
 * of go-xslt 0.5.1 and 0.5.2, by Tim Riep, Apache License 2.0, copied to the test
 * resources <code>go-xslt-local/xsd</code>): rules of the specification that no
 * case of the W3C suite covers, in the catalog format of the W3C suite. Every
 * case runs under XSD 1.0 and 1.1 unless its test group names the versions,
 * and every case must pass, except the open bugs of {@link #OPEN_BUGS}.
 *
 * @author Philip Helger
 */
public final class XsdGoXsltLocalCasesTest
{
  private static final String XLINK = "http://www.w3.org/1999/xlink";
  /**
   * Test groups (name/version) of open engine bugs, not run: the 1.1
   * restriction by what the content models match (XSD 1.1 Part 1, 3.4.6.4)
   * needs the content model automaton, which is not ported yet.
   */
  private static final ICommonsSet <String> OPEN_BUGS = new CommonsHashSet <> ("local-restriction-choice-of-sequence/1.1");

  /** The element children of a node with the local name, in order. */
  private static ICommonsList <IXdmNode> _children (final IXdmNode aNode, final String sLocalName)
  {
    final ICommonsList <IXdmNode> ret = new CommonsArrayList <> ();
    for (int i = 0; i < aNode.getChildCount (); i++)
    {
      final IXdmNode aChild = aNode.getChildAtIndex (i);
      if (aChild.isElement () && aChild.getName ().localName ().equals (sLocalName))
        ret.add (aChild);
    }
    return ret;
  }

  private static String _href (final IXdmNode aNode)
  {
    return aNode.getAttribute (XLINK, "href").getValue ();
  }

  /** The expected validity of a schema or instance test. */
  private static boolean _expectedValid (final IXdmNode aTest)
  {
    return "valid".equals (_children (aTest, "expected").getFirstOrNull ().getAttribute ("", "validity").getValue ());
  }

  /** Whether a test group applies to a version: without version tokens, to both. */
  private static boolean _appliesTo (final IXdmNode aGroup, final EXsdVersion eVersion)
  {
    final IXdmNode aAttr = aGroup.getAttribute ("", "version");
    if (aAttr == null)
      return true;
    boolean bAnyVersion = false;
    for (final String sToken : aAttr.getValue ().strip ().split ("\\s+"))
      if ("1.0".equals (sToken) || "1.1".equals (sToken))
      {
        bAnyVersion = true;
        if (sToken.equals (eVersion.getID ()))
          return true;
      }
    return !bAnyVersion;
  }

  @Test
  public void testLocalCases () throws XdmParseException, IOException
  {
    final Path aRoot = XsdTestSupport.resourceDir ("go-xslt-local/xsd");
    final IXdmNode aSuite = XsdNodes.rootElement (new XdmParser ().parse (aRoot.resolve ("suite.xml")));
    final ICommonsList <String> aWrong = new CommonsArrayList <> ();
    int nRun = 0;
    for (final IXdmNode aRef : _children (aSuite, "testSetRef"))
    {
      final Path aSetFile = aRoot.resolve (_href (aRef));
      final Path aSetDir = aSetFile.getParent ();
      final IXdmNode aSet = XsdNodes.rootElement (new XdmParser ().parse (aSetFile));
      for (final IXdmNode aGroup : _children (aSet, "testGroup"))
        for (final EXsdVersion eVersion : new EXsdVersion [] { EXsdVersion.V10, EXsdVersion.V11 })
        {
          if (!_appliesTo (aGroup, eVersion))
            continue;
          final IXdmNode aSchemaTest = _children (aGroup, "schemaTest").getFirstOrNull ();
          final ICommonsList <Path> aSchemaFiles = new CommonsArrayList <> ();
          for (final IXdmNode aDoc : _children (aSchemaTest, "schemaDocument"))
            aSchemaFiles.add (aSetDir.resolve (_href (aDoc)));
          final String sLabel = aGroup.getAttribute ("", "name").getValue () + "/" + eVersion.getID ();
          if (OPEN_BUGS.contains (sLabel))
            continue;
          XsdSchema aSchema = null;
          try
          {
            aSchema = XsdSchema.compileFiles (aSchemaFiles, eVersion, null);
          }
          catch (final XsdInvalidException | XsdUnsupportedException ex)
          {
            if (_expectedValid (aSchemaTest))
              aWrong.add (sLabel + ": schema not compiled: " + ex.getMessage ());
            continue;
          }
          nRun++;
          if (!_expectedValid (aSchemaTest))
          {
            aWrong.add (sLabel + ": invalid schema compiled");
            continue;
          }
          for (final IXdmNode aInstanceTest : _children (aGroup, "instanceTest"))
          {
            final String sName = aInstanceTest.getAttribute ("", "name").getValue ();
            final Path aInstance = aSetDir.resolve (_href (_children (aInstanceTest, "instanceDocument").getFirstOrNull ()));
            nRun++;
            try
            {
              final XsdValidationResult aResult = aSchema.validate (aInstance);
              if (aResult.valid () != _expectedValid (aInstanceTest))
                aWrong.add (sName + "/" + eVersion.getID () + ": valid=" + aResult.valid () + " " + aResult.errors ());
            }
            catch (final XsdUnsupportedException ex)
            {
              aWrong.add (sName + "/" + eVersion.getID () + ": unsupported: " + ex.getMessage ());
            }
          }
        }
    }
    assertTrue ("no case ran", nRun > 0);
    assertTrue (aWrong.toString (), aWrong.isEmpty ());
  }
}
