/*
 * Copyright 2025-2026 Chris de Vreeze
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package eu.cdevreeze.tryjava25.ffm.console;

import module java.base;
import com.google.common.base.Preconditions;

/**
 * Simple program parsing an XML document, using the "xml2" shared library via the {@link java.lang.foreign} API.
 * <p>
 * This is an inefficient program, but it does show how we can use "libxml2.so" in a Java program.
 * Of course, this is not the most efficient way to go about that.
 * <p>
 * To run this program, enable native access with "--enable-native-access=ALL-UNNAMED".
 *
 * @author Chris de Vreeze
 */
public class LibXml2Example {

    static void main(String... args) {
        Objects.checkIndex(0, args.length);
        Path documentPath = Path.of(args[0]);

        // See https://www.chilkatsoft.com/java-loadlibrary-linux.asp
        // Set the LD_LIBRARY_PATH environment variable to the parent directory of file libxml2.so.
        Preconditions.checkState(Optional.ofNullable(System.getenv("LD_LIBRARY_PATH")).stream().anyMatch(p -> !p.isBlank()));

        // Do not set system property "java.library.path" ourselves.
        // It picks up the above-mentioned environment variable, and adds default search paths
        System.out.println("java.library.path: " + System.getProperty("java.library.path"));

        // See https://dev.to/myfear/calling-native-libraries-from-java-with-the-foreign-function-memory-api-89b
        // Also see https://www.chilkatsoft.com/java-loadlibrary-linux.asp
        // File libxml2.so (prefix "lib" and extension ".so" removed to get the library name)
        System.loadLibrary("xml2");

        long elementCount = parseDocumentAndFindElementCount(documentPath);

        System.out.printf("Found %d elements in XML file %s%n", elementCount, documentPath);
        System.out.flush();
    }

    public static long parseDocumentAndFindElementCount(Path documentPath) {
        Linker nativeLinker = Linker.nativeLinker();

        SymbolLookup lib = SymbolLookup.loaderLookup();

        // See https://gnome.pages.gitlab.gnome.org/libxml2/html/parser_8h.html
        // Also see https://gnome.pages.gitlab.gnome.org/libxml2/html/tree_8h.html

        MethodHandle xmlReadFileMethod = nativeLinker.downcallHandle(
                lib.find("xmlReadFile").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT)
        );

        MethodHandle xmlCleanupParserMethod = nativeLinker.downcallHandle(
                lib.find("xmlCleanupParser").orElseThrow(),
                FunctionDescriptor.ofVoid()
        );

        MethodHandle xmlDocGetRootElementMethod = nativeLinker.downcallHandle(
                lib.find("xmlDocGetRootElement").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS)
        );

        MethodHandle xmlChildElementCountMethod = nativeLinker.downcallHandle(
                lib.find("xmlChildElementCount").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS)
        );

        MethodHandle xmlFirstElementChildMethod = nativeLinker.downcallHandle(
                lib.find("xmlFirstElementChild").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS)
        );

        MethodHandle xmlNextElementSiblingMethod = nativeLinker.downcallHandle(
                lib.find("xmlNextElementSibling").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS)
        );

        MethodHandle xmlFreeDocMethod = nativeLinker.downcallHandle(
                lib.find("xmlFreeDoc").orElseThrow(),
                FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)
        );

        try (Arena arena = Arena.ofConfined()) {
            // For a parsing example, see https://opensource.netapp.com/Data_ONTAP_9/9.6P12/libxml2-2.9.10/doc/examples/parse1.c

            MemorySegment parseResult = (MemorySegment) xmlReadFileMethod.invokeExact(
                    arena.allocateFrom(documentPath.toString()),
                    MemorySegment.NULL,
                    0
            );
            Preconditions.checkState(!parseResult.equals(MemorySegment.NULL));

            List<MemorySegment> elements = findAllElements(
                    parseResult,
                    xmlDocGetRootElementMethod,
                    xmlChildElementCountMethod,
                    xmlFirstElementChildMethod,
                    xmlNextElementSiblingMethod
            );
            long elementCount = elements.size();

            // I would like to get the element names as well
            // Yet that requires mapping a MemoryLayout on the MemorySegment of the XML element node
            // Without generating this memory layout from header file tree.h this is quite cumbersome

            xmlFreeDocMethod.invokeExact(parseResult);
            xmlCleanupParserMethod.invokeExact();
            return elementCount;
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    public static List<MemorySegment> findAllElements(
            MemorySegment doc,
            MethodHandle xmlDocGetRootElementMethod,
            MethodHandle xmlChildElementCountMethod,
            MethodHandle xmlFirstElementChildMethod,
            MethodHandle xmlNextElementSiblingMethod) {
        try {
            MemorySegment docElem = (MemorySegment) xmlDocGetRootElementMethod.invokeExact(doc);
            Preconditions.checkState(!docElem.equals(MemorySegment.NULL));

            return findDescendantOrSelfElements(
                    docElem,
                    xmlChildElementCountMethod,
                    xmlFirstElementChildMethod,
                    xmlNextElementSiblingMethod);
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    public static List<MemorySegment> findDescendantOrSelfElements(
            MemorySegment element,
            MethodHandle xmlChildElementCountMethod,
            MethodHandle xmlFirstElementChildMethod,
            MethodHandle xmlNextElementSiblingMethod) {
        List<MemorySegment> accElements = new ArrayList<>();
        findDescendantOrSelfElements(element, accElements, xmlChildElementCountMethod, xmlFirstElementChildMethod, xmlNextElementSiblingMethod);
        return List.copyOf(accElements);
    }

    private static void findDescendantOrSelfElements(
            MemorySegment element,
            List<MemorySegment> accElementNodes,
            MethodHandle xmlChildElementCountMethod,
            MethodHandle xmlFirstElementChildMethod,
            MethodHandle xmlNextElementSiblingMethod) {
        // Recursive
        try {
            long childElementCount = (long) xmlChildElementCountMethod.invokeExact(element);

            accElementNodes.add(element);

            if (childElementCount == 0) {
                return;
            } else {
                Preconditions.checkState(childElementCount >= 1);
                long cnt = 1L;

                MemorySegment childElement = (MemorySegment) xmlFirstElementChildMethod.invokeExact(element);

                // Recursion
                findDescendantOrSelfElements(
                        childElement,
                        accElementNodes,
                        xmlChildElementCountMethod,
                        xmlFirstElementChildMethod,
                        xmlNextElementSiblingMethod
                );

                for (long idx = 1; idx < childElementCount; idx++) {
                    childElement = (MemorySegment) xmlNextElementSiblingMethod.invokeExact(childElement);

                    // Recursion
                    findDescendantOrSelfElements(
                            childElement,
                            accElementNodes,
                            xmlChildElementCountMethod,
                            xmlFirstElementChildMethod,
                            xmlNextElementSiblingMethod
                    );
                }
            }
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }
}
