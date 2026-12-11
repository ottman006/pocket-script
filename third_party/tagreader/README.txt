Tag digit reader (built for Unit Locator, ported to JS in the web page).
tagread.js  - the working JavaScript version (pure code, no page needed). Steps:
  tagInk_  : colored ink = saturation above the Otsu cut (after a small blur)
  tagBlobs_/tagPick_ : 8-connected blobs; keep digit-sized ones (size within 0.5-1.35x of the top-4 median; area 0.25-3x median)
  tagAnalyse : fits a line through the digits, nudges it using the bottoms/tops of the digits (up to 3 times), gives the angle
  tagDigits : draws each digit level into a 20x28 box (height->24 rows, width capped at 16, same scale, centered)
  tagClassify : 560 -> 128 (ReLU) -> 10 network, int8 weights in TAGNET (model.json has the same data)
  tagRead : text + "sure" flag (false if any digit p<0.8 or a digit is shorter than 0.8x the tallest)
Python files (feat.py gen.py fonts.py final.py real.py) are how the network was trained: bold fonts
squashed/thickened/tilted/washed out plus the real 3,2,1,4 digits from one photo. Results: 99% per digit on
fonts it never saw; 196/200 simulated tags in unseen fonts (all 4 misses flagged "not sure").
Only digits 3,2,1,4 have been seen in the real tag font. Retrain when more real digits are available.
