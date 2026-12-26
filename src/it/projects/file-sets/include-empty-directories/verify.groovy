/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

import java.util.zip.ZipFile

assert new File(basedir, 'src/main/empty').isDirectory()
assert new File(basedir, '.mvn/target/project-local-repo').isDirectory()

File assembly = new File(basedir, 'target/include-empty-directories-1.0-src.zip')
assert assembly.isFile()

List<String> entries = new ZipFile(assembly).withCloseable { zip -> zip.entries().collect { it.name } }

// default: every directory selected by the file set is added, also those without files
assert entries.contains('with-empty/src/main/empty/')
assert entries.contains('with-empty/.mvn/')
assert entries.contains('with-empty/src/main/resources/file.txt')

// includeEmptyDirectories false: only directories that hold a file in or below them are added
assert !entries.contains('without-empty/src/main/empty/')
assert !entries.contains('without-empty/.mvn/')
assert entries.contains('without-empty/src/main/resources/file.txt')
['without-empty/', 'without-empty/src/', 'without-empty/src/main/', 'without-empty/src/main/resources/'].each {
    assert entries.contains(it) : "directory entry $it is missing"
}

// apart from the directories without files, both file sets add the same entries
List<String> withEmpty = entries.findAll { it.startsWith('with-empty/') }.collect { it - 'with-empty/' }
List<String> withoutEmpty = entries.findAll { it.startsWith('without-empty/') }.collect { it - 'without-empty/' }
assert withEmpty - ['src/main/empty/', '.mvn/'] == withoutEmpty

return true
