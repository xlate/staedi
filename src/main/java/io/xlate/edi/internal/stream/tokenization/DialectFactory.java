/*******************************************************************************
 * Copyright 2017 xlate.io LLC, http://www.xlate.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 ******************************************************************************/
package io.xlate.edi.internal.stream.tokenization;

import io.xlate.edi.internal.stream.StaEDIStreamLocation;

public interface DialectFactory {

    enum DialectTag {
        X12("ISA"),
        EDIFACT_A("UNA"),
        EDIFACT_B("UNB"),
        TRADACOMS("STX");

        private String tag;

        DialectTag(String tag) {
            this.tag = tag;
        }

        public static DialectTag fromValue(String tag) {
            for (DialectTag d : DialectTag.values()) {
                if (d.tag.equals(tag)) {
                    return d;
                }
            }
            return null;
        }
    }

    public static Dialect getDialect(char[] buffer, int start, int length, StaEDIStreamLocation location, CharacterSet characters) throws EDIException {
        String tag = new String(buffer, start, length);
        return getDialect(tag, location, characters);
    }

    public static Dialect getDialect(String tag, StaEDIStreamLocation location, CharacterSet characters) throws EDIException {
        DialectTag type = DialectTag.fromValue(tag);

        if (type != null) {
            Dialect dialect;

            switch (type) {
            case X12:
                dialect = new X12Dialect(characters);
                break;
            case TRADACOMS:
                dialect = new TradacomsDialect(characters);
                break;
            default:
                dialect = new EDIFACTDialect(tag, location, characters);
                break;
            }

            return dialect;
        }

        throw new EDIException(EDIException.UNSUPPORTED_DIALECT, tag);
    }
}
