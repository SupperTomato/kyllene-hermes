# The React runtime in replies (reply-cards)

`shared/ui/src/commonMain/composeResources/files/replycards/react-runtime.js` is what a ```tsx / ```jsx card runs in the
sandboxed widget viewer when the user taps Run: React 18.3.1 and ReactDOM 18.3.1 (their UMD production builds) and
Sucrase 3.35.1 (TypeScript + JSX to plain JavaScript, on the device), 448 KB. Licences: `react-runtime-LICENSES.txt`
beside it.

To rebuild it (in an empty folder outside the repo, with npm):

1. `npm install --ignore-scripts sucrase@3.35.1 react@18.3.1 react-dom@18.3.1 esbuild@0.24.0`
2. `python3 -I cjsbundle.py node_modules sucrase HeraldSucrase sucrase.bundle.js` (Sucrase's CommonJS build as one
   script that sets `window.HeraldSucrase`; requires inside the code Sucrase generates are left alone)
3. `node_modules/@esbuild/linux-x64/bin/esbuild --minify --target=es2019 --legal-comments=none < sucrase.bundle.js > sucrase.min.js`
   (from stdin, so esbuild reads no package.json)
4. Concatenate a one-line licence header, `react/umd/react.production.min.js`, `react-dom/umd/react-dom.production.min.js`
   and `sucrase.min.js`, each followed by a newline.
