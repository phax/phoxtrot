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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.phoxtrot.xpath.context.EXsdVersion;

/**
 * Test class for the XML declaration of instances validated from text: an encoding name that is no
 * <code>EncName</code> (XML 1.0 production 81) makes the instance not well-formed, a version number
 * 1.x other than 1.0 and 1.1 is read as 1.0 (section 2.8). Ported from go-xslt
 * (TestWellFormedSources).
 *
 * @author Philip Helger
 */
public final class XsdXmlDeclarationTest
{
  @Test
  public void testValidateText ()
  {
    final XsdSchema aSchema = XsdSchema.compile (new CommonsArrayList <> (XsdSchemaSource.ofText ("<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'>" +
                                                                                                "<xs:element name='a' type='xs:string'/></xs:schema>",
                                                                                                null)),
                                                 EXsdVersion.V11,
                                                 new XsdCompileOptions ());
    for (final String sDecl : new String [] { "",
                                              "<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
                                              "<?xml\n version = '1.0'\tencoding = 'utf-8' standalone = 'no' ?>\n",
                                              "<?xml version=\"1.2\"?>",
                                              "<?xml version='1.10' standalone='yes'?>" })
      assertTrue (sDecl, aSchema.validateText (sDecl + "<a>x</a>").valid ());
    for (final String sDecl : new String [] { "<?xml version=\"1.0\" encoding=\"\"?>",
                                              "<?xml version=\"1.0\" encoding=\" UTF-8\"?>",
                                              "<?xml version=\"1.0\" encoding=\"8bit\"?>",
                                              "<?xml version=\"2.0\"?>" })
      assertFalse (sDecl, aSchema.validateText (sDecl + "<a>x</a>").valid ());
  }
}
