# Vendored Lingua Franca test files

Unmodified copies of 20 files from the `test/` directory of
<https://github.com/lf-lang/lingua-franca>, commit `f98cfbed83cb1b994aaadc414884198110c1b34a`.
Paths below this directory are the paths below `test/` in that repository.

The scenarios of `features/020-lf-parser` and `features/021-lf-formatter` parse each file, compare
the result with the reference results, format it and check the round trip and idempotence, so CI
covers real LF files without the full corpus.

License: these files are part of Lingua Franca, distributed under the BSD 2-Clause License
(<https://github.com/lf-lang/lingua-franca/blob/master/LICENSE.md>), copyright the Lingua Franca
contributors.
