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

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.eval.XPathEvaluator;
import com.helger.phoxtrot.xpath.ops.AtomicComparator;
import com.helger.phoxtrot.xpath.value.XdmArray;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmMap;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Function family: the map: namespace functions (F&amp;O 3.1 section 17.1).
 *
 * @author Philip Helger
 */
@Immutable
public final class FnMap
{
  @PresentForCodeCoverage
  private static final FnMap INSTANCE = new FnMap ();

  private FnMap ()
  {}

  /**
   * @param aArgs
   *        The arguments.
   * @param nIndex
   *        The index of a <code>map(*)</code> argument.
   * @return The map.
   */
  @NonNull
  private static XdmMap _map (@NonNull final List <XdmSequence> aArgs, final int nIndex)
  {
    return (XdmMap) aArgs.get (nIndex).get (0);
  }

  /**
   * @param aArgs
   *        The arguments.
   * @param nIndex
   *        The index of an <code>xs:anyAtomicType</code> argument.
   * @return The atomic value.
   */
  @NonNull
  private static XdmAtomic _atomic (@NonNull final List <XdmSequence> aArgs, final int nIndex)
  {
    return (XdmAtomic) aArgs.get (nIndex).get (0);
  }

  /**
   * <code>map:merge($maps as map(*)*[, $options as map(*)]) as map(*)</code>
   * (F&amp;O 3.1 section 17.1.2). The <code>duplicates</code> option (default
   * <code>use-first</code>) is validated first, even if there is nothing to
   * merge. No map gives the empty map, a single map is returned as it is.
   * Otherwise the entries are added map by map, in order; for a key that is
   * already present, <code>reject</code> raises FOJS0003,
   * <code>use-last</code> replaces the value, <code>combine</code> appends the
   * new value to the old one, and <code>use-first</code> and
   * <code>use-any</code> keep the first value. Checks for interruption once
   * per input map.
   *
   * @param aCtx
   *        The dynamic context of the call.
   * @param aArgs
   *        The arguments.
   * @return The merged map.
   * @throws XPathException
   *         FOJS0005 for an unknown <code>duplicates</code> value, FOJS0003
   *         for a duplicate key with <code>reject</code>, XPTY0004 if the
   *         option is not a string.
   */
  @NonNull
  private static XdmSequence _merge (@NonNull final DynamicContext aCtx, @NonNull final List <XdmSequence> aArgs)
  {
    String sDuplicates = "use-first";
    if (aArgs.size () > 1)
    {
      final XdmSequence aValue = FnOptionMap.getOption (_map (aArgs, 1), "duplicates", FnOptionMap.STRING, aCtx);
      if (aValue != null)
        sDuplicates = ((XdmAtomic) aValue.get (0)).getString ();
    }
    switch (sDuplicates)
    {
      case "reject":
      case "use-first":
      case "use-last":
      case "use-any":
      case "combine":
        break;
      default:
        throw XPathException.of ("FOJS0005", "Invalid value '" + sDuplicates + "' for option 'duplicates'");
    }
    final XdmSequence aMaps = aArgs.get (0);
    if (aMaps.isEmpty ())
      return XdmSequence.of (XdmMap.EMPTY);
    if (aMaps.isSingleton ())
      return aMaps;
    final XdmMap.Builder aBuilder = new XdmMap.Builder ();
    // The values of the combined keys, by map key: one builder per key instead of a new
    // concatenation per duplicate
    final Map <Object, XdmSequence.Builder> aCombined = "combine".equals (sDuplicates) ? new HashMap <> () : null;
    for (final IXdmItem aItem : aMaps)
    {
      aCtx.checkInterrupt ();
      for (final XdmMap.Entry aEntry : ((XdmMap) aItem).entries ())
      {
        final XdmSequence aOld = aBuilder.get (aEntry.key ());
        if (aOld == null)
          aBuilder.put (aEntry.key (), aEntry.value ());
        else
          switch (sDuplicates)
          {
            case "reject":
              throw XPathException.of ("FOJS0003", "Duplicate key '" + aEntry.key ().getLexical () + "' in map:merge");
            case "use-last":
              aBuilder.put (aEntry.key (), aEntry.value ());
              break;
            case "combine":
            {
              // Optimisation: a key with many values is not copied again for each one
              final XdmSequence.Builder aValues = aCombined.computeIfAbsent (AtomicComparator.getMapKey (aEntry.key ()),
                                                                             k -> new XdmSequence.Builder ().addAll (aOld));
              aValues.addAll (aEntry.value ());
              // Keep the key's place; its value is set once all maps are read
              break;
            }
            default:
              // use-first, use-any: keep the first
              break;
          }
      }
    }
    if (aCombined != null && !aCombined.isEmpty ())
      // Backwards, so that the key of the last duplicate is kept, as one put per duplicate kept it
      for (int i = aMaps.size () - 1; i >= 0; --i)
        for (final XdmMap.Entry aEntry : ((XdmMap) aMaps.get (i)).entries ())
        {
          final XdmSequence.Builder aValues = aCombined.remove (AtomicComparator.getMapKey (aEntry.key ()));
          if (aValues != null)
            aBuilder.put (aEntry.key (), aValues.build ());
        }
    return XdmSequence.of (aBuilder.build ());
  }

  /**
   * <code>map:find($input as item()*, $key as xs:anyAtomicType) as
   * array(*)</code> (F&amp;O 3.1 section 17.1.7): collect the values of every
   * map with that key found anywhere in the input, searching recursively
   * through the values of map entries and the members of arrays. The walk is
   * pre-order depth-first in input order with an explicit stack, so deep
   * nesting cannot overflow the Java stack; items that are neither maps nor
   * arrays are skipped. Checks for interruption every 1024 items.
   *
   * @param aCtx
   *        The dynamic context of the call.
   * @param aArgs
   *        The input and the key.
   * @return An array with one member per match, in the order found.
   */
  @NonNull
  private static XdmSequence _find (@NonNull final DynamicContext aCtx, @NonNull final List <XdmSequence> aArgs)
  {
    final XdmAtomic aKey = _atomic (aArgs, 1);
    final XdmArray.Builder aResult = new XdmArray.Builder ();
    // Pre-order depth-first walk with an explicit stack of pending items
    final ArrayDeque <IXdmItem> aStack = new ArrayDeque <> ();
    final XdmSequence aInput = aArgs.get (0);
    for (int i = aInput.size () - 1; i >= 0; --i)
      aStack.push (aInput.get (i));
    int nSteps = 0;
    while (!aStack.isEmpty ())
    {
      if ((++nSteps & 0x3ff) == 0)
        aCtx.checkInterrupt ();
      final IXdmItem aItem = aStack.pop ();
      if (aItem instanceof final XdmMap aMap)
      {
        final XdmSequence aValue = aMap.get (aKey);
        if (aValue != null)
          aResult.add (aValue);
        final List <XdmMap.Entry> aEntries = aMap.getAllEntries ();
        for (int i = aEntries.size () - 1; i >= 0; --i)
        {
          final XdmSequence aEntryValue = aEntries.get (i).value ();
          for (int j = aEntryValue.size () - 1; j >= 0; --j)
            aStack.push (aEntryValue.get (j));
        }
      }
      else
        if (aItem instanceof final XdmArray aArray)
        {
          for (int i = aArray.size () - 1; i >= 0; --i)
          {
            final XdmSequence aMember = aArray.get (i);
            for (int j = aMember.size () - 1; j >= 0; --j)
              aStack.push (aMember.get (j));
          }
        }
    }
    return XdmSequence.of (aResult.build ());
  }

  /**
   * <code>map:for-each($map as map(*), $action as function(xs:anyAtomicType,
   * item()*) as item()*) as item()*</code> (F&amp;O 3.1 section 17.1.11): call
   * the function with every key and value, in the iteration order of the map,
   * and concatenate the results. Checks for interruption before every call.
   *
   * @param aCtx
   *        The dynamic context of the call.
   * @param aArgs
   *        The map and the function.
   * @return The concatenated results.
   */
  @NonNull
  private static XdmSequence _forEach (@NonNull final DynamicContext aCtx, @NonNull final List <XdmSequence> aArgs)
  {
    final XdmMap aMap = _map (aArgs, 0);
    final IXdmItem aFunc = aArgs.get (1).get (0);
    final XdmSequence.Builder aBuilder = new XdmSequence.Builder ();
    for (final XdmMap.Entry aEntry : aMap.entries ())
    {
      aCtx.checkInterrupt ();
      aBuilder.addAll (XPathEvaluator.callFunction (aCtx,
                                                    aFunc,
                                                    List.of (XdmSequence.of (aEntry.key ()), aEntry.value ())));
    }
    return aBuilder.build ();
  }

  /**
   * @param aMap
   *        A map.
   * @return The keys of the map in its iteration order (<code>map:keys</code>,
   *         F&amp;O 3.1 section 17.1.4).
   */
  @NonNull
  private static XdmSequence _keys (@NonNull final XdmMap aMap)
  {
    final XdmSequence.Builder aBuilder = new XdmSequence.Builder ();
    for (final XdmMap.Entry aEntry : aMap.entries ())
      aBuilder.add (aEntry.key ());
    return aBuilder.build ();
  }

  /**
   * @param aMap
   *        A map.
   * @param aKey
   *        The key, compared by the same-key rules of the map.
   * @return The value of the entry, or the empty sequence if there is none
   *         (<code>map:get</code>, F&amp;O 3.1 section 17.1.6).
   */
  @NonNull
  private static XdmSequence _get (@NonNull final XdmMap aMap, @NonNull final XdmAtomic aKey)
  {
    final XdmSequence ret = aMap.get (aKey);
    return ret == null ? XdmSequence.EMPTY : ret;
  }

  @NonNull
  private static XdmSequence _one (@NonNull final IXdmItem aItem)
  {
    return XdmSequence.of (aItem);
  }

  /**
   * Register the functions of F&amp;O 3.1 section 17.1: <code>map:merge</code>
   * (arity 1 and 2), <code>map:size</code>, <code>map:keys</code>,
   * <code>map:contains</code>, <code>map:get</code>, <code>map:find</code>,
   * <code>map:put</code> (a new map, the input stays unchanged),
   * <code>map:entry</code>, <code>map:remove</code> (any number of keys, keys
   * that are absent are ignored) and <code>map:for-each</code>.
   *
   * @param aLib
   *        The library to register into.
   */
  public static void register (@NonNull final FunctionLibrary aLib)
  {
    final String sNS = FunctionLibrary.NS_MAP;
    aLib.register (sNS, "merge", "(map(*)*) as map(*)", FnMap::_merge);
    aLib.register (sNS, "merge", "(map(*)*, map(*)) as map(*)", FnMap::_merge);
    aLib.register (sNS,
                   "size",
                   "(map(*)) as xs:integer",
                   (aCtx, aArgs) -> _one (XdmAtomic.integer (_map (aArgs, 0).size ())));
    aLib.register (sNS, "keys", "(map(*)) as xs:anyAtomicType*", (aCtx, aArgs) -> _keys (_map (aArgs, 0)));
    aLib.register (sNS,
                   "contains",
                   "(map(*), xs:anyAtomicType) as xs:boolean",
                   (aCtx, aArgs) -> _one (XdmAtomic.bool (_map (aArgs, 0).containsKey (_atomic (aArgs, 1)))));
    aLib.register (sNS,
                   "get",
                   "(map(*), xs:anyAtomicType) as item()*",
                   (aCtx, aArgs) -> _get (_map (aArgs, 0), _atomic (aArgs, 1)));
    aLib.register (sNS, "find", "(item()*, xs:anyAtomicType) as array(*)", FnMap::_find);
    aLib.register (sNS,
                   "put",
                   "(map(*), xs:anyAtomicType, item()*) as map(*)",
                   (aCtx, aArgs) -> _one (_map (aArgs, 0).put (_atomic (aArgs, 1), aArgs.get (2))));
    aLib.register (sNS,
                   "entry",
                   "(xs:anyAtomicType, item()*) as map(*)",
                   (aCtx, aArgs) -> _one (XdmMap.of (_atomic (aArgs, 0), aArgs.get (1))));
    aLib.register (sNS,
                   "remove",
                   "(map(*), xs:anyAtomicType*) as map(*)",
                   (aCtx, aArgs) -> _one (_map (aArgs, 0).removeAll (aArgs.get (1))));
    aLib.register (sNS,
                   "for-each",
                   "(map(*), function(xs:anyAtomicType, item()*) as item()*) as item()*",
                   FnMap::_forEach);
  }
}
