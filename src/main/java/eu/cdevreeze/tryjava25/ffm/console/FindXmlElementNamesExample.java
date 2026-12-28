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
import eu.cdevreeze.tryjava25.ffm.generated.libxml2.parser_h;
import eu.cdevreeze.tryjava25.ffm.generated.libxml2.tree_h;
import eu.cdevreeze.tryjava25.ffm.generated.libxml2.xmlNode;
import eu.cdevreeze.tryjava25.ffm.generated.libxml2.xmlNs;

import javax.xml.namespace.QName;

/**
 * Simple program finding the element names in an XML document, using the "xml2" shared library via the
 * {@link java.lang.foreign} API. This program uses "jextract" output for the libxml2-dev C library.
 * <p>
 * This is an inefficient program, but it does show how we can use "libxml2.so" in a Java program.
 * Of course, this is not the most efficient way to go about that.
 * <p>
 * To run this program, enable native access with "--enable-native-access=ALL-UNNAMED".
 * <p>
 * Before running the program, a few preparations are needed. In my case, on Ubuntu, I needed to follow
 * the steps mentioned below.
 * <p>
 * First I needed to obtain the C header files for "libxml2". To get those header files, I needed to install
 * shared C library "libxml2-dev" instead. See
 * <a href="https://askubuntu.com/questions/1330954/header-file-path">header file path libxml2</a>.
 * <p>
 * After that, I needed to use "jextract" to generate the FFM artifacts (memory layouts, method handles etc.)
 * for this "libxml2(-dev)" C library. In my case, after putting "jextract-25" under directory "./jextract":
 * {@snippet lang=sh :
 * jextract/jextract-25/bin/jextract \
 *   -l :/usr/lib/x86_64-linux-gnu/libxml2.so.2 \
 *   --output ./generated/src/main/java \
 *   -t eu.cdevreeze.tryjava25.ffm.generated.libxml2 \
 *   -I /usr/include/libxml2/ \
 *   /usr/include/libxml2/libxml/tree.h
 *}
 * and
 * {@snippet lang=sh :
 * jextract/jextract-25/bin/jextract \
 *   -l :/usr/lib/x86_64-linux-gnu/libxml2.so.2 \
 *   --output ./generated/src/main/java \
 *   -t eu.cdevreeze.tryjava25.ffm.generated.libxml2 \
 *   -I /usr/include/libxml2/ \
 *   /usr/include/libxml2/libxml/parser.h
 *}
 * For more on "jextract", see
 * <a href="https://docs.oracle.com/en/java/javase/25/core/call-native-functions-jextract.html">jextract</a>.
 * For "jextract" on IBM Semeru (which I did not use), see
 * <a href="https://www.ibm.com/docs/en/semeru-runtime-ce-z/25.0.0?topic=reference-semeru-jextract-user-guide">jextract on Semeru</a>.
 * <p>
 * For more on "libxml2" from a developer standpoint ("Java programmer using FFM against C libraries"), see
 * e.g. <a href="https://gnome.pages.gitlab.gnome.org/libxml2/html/tree_8h.html">tree_8h</a>,
 * <a href="https://gnome.pages.gitlab.gnome.org/libxml2/html/parser_8h.html">parser_8h</a> and
 * <a href="https://opensource.netapp.com/Data_ONTAP_9/9.6P12/libxml2-2.9.10/doc/examples/index.html">libxml2 examples</a>.
 * Also see <a href="https://www.codeguru.com/database/libxml2-everything-you-need-in-an-xml-library/">libxml2 example</a>.
 *
 * @author Chris de Vreeze
 */
public class FindXmlElementNamesExample {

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

        Map<QName, Integer> elementNameCounts = parseDocumentAndFindElementNameCounts(documentPath);

        elementNameCounts.entrySet()
                .stream()
                .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                .forEach(kv -> System.out.printf("Element name %s occurred %d times%n", kv.getKey(), kv.getValue()));
        System.out.flush();

        System.out.println();
        System.out.printf(
                "Total element count: %d%n",
                elementNameCounts.values().stream().mapToInt(Integer::intValue).sum()
        );
        System.out.flush();
    }

    public static Map<QName, Integer> parseDocumentAndFindElementNameCounts(Path documentPath) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment parseResult = tree_h.xmlReadFile(
                    arena.allocateFrom(documentPath.toString()),
                    MemorySegment.NULL,
                    0
            );
            Preconditions.checkState(!parseResult.equals(MemorySegment.NULL));

            List<MemorySegment> elements = findAllElements(parseResult);
            Map<QName, Integer> qnameFrequencies =
                    elements.stream()
                            .collect(
                                    Collectors.groupingBy(
                                            FindXmlElementNamesExample::extractQName,
                                            Collectors.summingInt(_ -> 1)
                                    )
                            ).entrySet()
                            .stream()
                            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

            tree_h.xmlFreeDoc(parseResult);
            parser_h.xmlCleanupParser();
            return qnameFrequencies;
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    public static List<MemorySegment> findAllElements(MemorySegment doc) {
        try {
            MemorySegment docElem = tree_h.xmlDocGetRootElement(doc);
            Preconditions.checkState(!docElem.equals(MemorySegment.NULL));

            return findDescendantOrSelfElements(docElem);
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    public static List<MemorySegment> findDescendantOrSelfElements(MemorySegment element) {
        List<MemorySegment> accElements = new ArrayList<>();
        findDescendantOrSelfElements(element, accElements);
        return List.copyOf(accElements);
    }

    private static void findDescendantOrSelfElements(MemorySegment element, List<MemorySegment> accElementNodes) {
        // Recursive
        try {
            long childElementCount = tree_h.xmlChildElementCount(element);
            accElementNodes.add(element);

            if (childElementCount != 0) {
                Preconditions.checkState(childElementCount >= 1);
                MemorySegment childElement = tree_h.xmlFirstElementChild(element);

                // Recursion
                findDescendantOrSelfElements(childElement, accElementNodes);

                for (long idx = 1; idx < childElementCount; idx++) {
                    childElement = tree_h.xmlNextElementSibling(childElement);

                    // Recursion
                    findDescendantOrSelfElements(childElement, accElementNodes);
                }
            }
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    private static QName extractQName(MemorySegment element) {
        String localPart = xmlNode.name(element).getString(0);
        MemorySegment namespace = xmlNode.ns(element);

        String namespaceUri = namespace == null || namespace.equals(MemorySegment.NULL) ? "" :
                Optional.ofNullable(xmlNs.href(namespace)).stream().allMatch(v -> v.equals(MemorySegment.NULL)) ? "" :
                        xmlNs.href(Objects.requireNonNull(namespace)).getString(0);
        String prefix = namespace == null || namespace.equals(MemorySegment.NULL) ? "" :
                Optional.ofNullable(xmlNs.prefix(namespace)).stream().allMatch(v -> v.equals(MemorySegment.NULL)) ? "" :
                        xmlNs.prefix(Objects.requireNonNull(namespace)).getString(0);

        return new QName(namespaceUri, localPart, prefix);
    }
}
