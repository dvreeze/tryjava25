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
 * Simple program concatenating 2 strings, using the {@link java.lang.foreign} API.
 * The strings are strings of bytes in UTF-8 encoding.
 * <p>
 * To run this program, enable native access with "--enable-native-access=ALL-UNNAMED".
 *
 * @author Chris de Vreeze
 */
public class StringConcatExample {

    static void main(String... args) {
        Objects.checkIndex(1, args.length);
        String str1 = args[0];
        String str2 = args[1];

        String resultStr = concatStrings(str1, str2);

        System.out.printf("String concatenation result: %s%n", resultStr);
        System.out.flush();
    }

    public static String concatStrings(String str1, String str2) {
        Linker nativeLinker = Linker.nativeLinker();

        SymbolLookup stdlib = nativeLinker.defaultLookup();
        // See https://en.cppreference.com/c/string/byte/strcat
        // "char* strcat( char* dest, const char* src );"
        MemorySegment strCatSymbol = stdlib.find("strcat").orElseThrow();

        // Each of the 2 string arguments is a pointer to (byte) char (the first char in the array), so an ADDRESS
        FunctionDescriptor strCatDescriptor = FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS);
        Preconditions.checkState(
                strCatDescriptor.toMethodType()
                        .equals(MethodType.methodType(MemorySegment.class, MemorySegment.class, MemorySegment.class))
        );

        // Finally, we have the native function to call as a MethodHandle.
        MethodHandle strCatMethod = nativeLinker.downcallHandle(strCatSymbol, strCatDescriptor);

        // Let's now turn to the function argument, as a MemorySegment that the function expects.

        try (Arena arena = Arena.ofConfined()) {
            // The string is converted to a UTF-8 encoded null-terminated string, to be passed to the strlen function
            MemorySegment str2ArgSegment = arena.allocateFrom(str2);
            MemorySegment str1ArgSegment = arena.allocate(
                    MemoryLayout.sequenceLayout(256, ValueLayout.JAVA_BYTE)
            );
            str1ArgSegment.setString(0, str1, StandardCharsets.UTF_8);

            MemorySegment result = concatStrings(strCatMethod, str1ArgSegment, str2ArgSegment);
            return result.getString(0, StandardCharsets.UTF_8);
        }
    }

    public static MemorySegment concatStrings(MethodHandle strConcatMethod, MemorySegment destination, MemorySegment source) {
        try {
            MemorySegment _ = (MemorySegment) strConcatMethod.invokeExact(destination, source);
            return destination;
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }
}
