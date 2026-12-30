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

public interface EventHandler extends ElementDataHandler, ValidationEventHandler {

    void interchangeBegin(Dialect dialect);

    void interchangeEnd();

    boolean segmentBegin(String tag);

    boolean segmentEnd();

    boolean compositeBegin(boolean isNil, boolean derived);

    boolean compositeEnd(boolean isNil);

    /**
     * Determine whether more element values are held, waiting for the remainder of
     * their segment, than the reader allows.
     *
     * @return true when reading may not continue
     */
    default boolean isValueLimitExceeded() {
        return false;
    }

    /**
     * Discard the events that have not been given to the application.
     */
    default void resetEvents() {
        // No events are held by default
    }

}
