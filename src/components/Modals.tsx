import React from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { History, Home, RefreshCw, RotateCcw, X } from 'lucide-react';

interface RulesModalProps {
  open: boolean;
  onClose: () => void;
}

export const RulesModal: React.FC<RulesModalProps> = ({ open, onClose }) => {
  return (
    <AnimatePresence>
      {open && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/72"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-rules-title"
          onClick={onClose}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.95, y: 8 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.96, y: 6 }}
            transition={{ duration: 0.18 }}
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-md max-h-[85dvh] flex flex-col rounded-2xl bg-[#072618] border border-[#D4AF37]/35 shadow-2xl overflow-hidden"
          >
            <div className="flex items-center justify-between px-5 py-3.5 border-b border-[#D4AF37]/20">
              <h2 id="dak-rules-title" className="text-base sm:text-lg font-extrabold text-[#F3CE67]">
                ডাক (Dak) — খেলার নিয়মাবলী
              </h2>
              <button
                type="button"
                onClick={onClose}
                aria-label="বন্ধ করুন"
                className="w-9 h-9 rounded-lg flex items-center justify-center text-[#C4DDD0] hover:text-white hover:bg-white/10 transition-colors cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <div className="p-5 overflow-y-auto space-y-4 text-sm text-[#DFECE4] leading-relaxed">
              <div>
                <h3 className="font-bold text-[#F3CE67] mb-1">১. ২v২ দল ও ৫-৪-৪ তাস ভাগ</h3>
                <p className="text-[#C7DDD0]">
                  <strong className="text-white">টিম X:</strong> আপনি (দক্ষিণ) ও পার্টনার (উত্তর)।{' '}
                  <strong className="text-white">টিম Y:</strong> বট ১ (পশ্চিম) ও বট ২ (পূর্ব)।
                  প্রতি রাউন্ডে সোনালি <strong className="text-[#F6D365]">D</strong> ডিলার ব্যাজ ঘড়ির কাঁটার দিকে ঘোরে।
                  প্রথমে ৫টি করে তাস দেওয়া হয়, ডাক ও তুরুপ লুকানোর পর আরও ৪টি ও শেষ ৪টি করে তাস (মোট ১৩ তাস) দেওয়া হয়।
                </p>
              </div>

              <div>
                <h3 className="font-bold text-[#F3CE67] mb-1">২. ডাক পর্ব (৭–১৩) ও অটো-৭ নিয়ম</h3>
                <p className="text-[#C7DDD0]">
                  ডিলারের পরের খেলোয়াড় থেকে ঘড়ির কাঁটার দিকে ডাক শুরু হয় এবং ডিলারে শেষ হয়।
                  সর্বনিম্ন ডাক <strong className="text-white">৭</strong>, সর্বোচ্চ <strong className="text-white">১৩</strong>।
                  আগের ডাকের চেয়ে বেশি ডাকতে হবে অথবা <strong className="text-white">পাস</strong> করতে হবে।
                  প্রথম ৩ জনই পাস করলে ডিলার স্বয়ংক্রিয়ভাবে <strong className="text-[#F3CE67]">৭ (অটো ডাক)</strong> পায়।
                </p>
              </div>

              <div>
                <h3 className="font-bold text-[#F3CE67] mb-1">৩. লুকানো তুরুপ ও "তুরুপ দেখান"</h3>
                <p className="text-[#C7DDD0]">
                  সর্বোচ্চ ডাককারী ১টি তাস উল্টো করে টেবিলের মাঝে{' '}
                  <strong className="text-[#F3CE67]">লুকানো তুরুপ</strong> ঘরে রাখে।
                  খেলার সময় চলমান রঙের (lead suit) তাস হাতে না থাকলে{' '}
                  <strong className="text-white">"তুরুপ দেখান"</strong> চেপে তুরুপ প্রকাশ করা যায়।
                  প্রকাশিত হলে তাসটি ডাককারীর হাতে ফিরে যায় এবং তখন থেকে তুরুপ অন্য সব রঙকে কাটে।
                </p>
              </div>

              <div>
                <h3 className="font-bold text-[#F3CE67] mb-1">৪. ডাক বনাম ৫ স্কোরিং</h3>
                <p className="text-[#C7DDD0] mb-1.5">
                  ১৩ হাত শেষে ডাক টিমের লক্ষ্য = ডাক সংখ্যা (<strong className="text-white">B</strong>) এবং বিপক্ষ টিমের স্থির লক্ষ্য = <strong className="text-white">৫</strong> হাত:
                </p>
                <ul className="space-y-1 text-xs sm:text-sm text-[#C7DDD0] list-disc pl-4">
                  <li>
                    ডাক টিম ব্যর্থ (&lt; B): ডাক টিম <strong className="text-[#F87171]">-B</strong>, বিপক্ষ টিম <strong className="text-[#4ADE80]">+5</strong>।
                  </li>
                  <li>
                    ডাক টিম সফল (&ge; B) ও বিপক্ষ ব্যর্থ (&lt; 5): ডাক টিম <strong className="text-[#4ADE80]">+B</strong>, বিপক্ষ টিম <strong className="text-[#F87171]">-5</strong>।
                  </li>
                  <li>
                    উভয় দলই সফল (&ge; B এবং &ge; 5): ডাক টিম <strong className="text-[#4ADE80]">+B</strong>, বিপক্ষ টিম <strong className="text-[#4ADE80]">+5</strong>।
                  </li>
                </ul>
              </div>
            </div>

            <div className="px-5 py-3 border-t border-[#D4AF37]/20 flex justify-end">
              <button
                type="button"
                onClick={onClose}
                className="dak-gold-button h-10 px-6 rounded-lg text-sm font-bold text-[#251503] cursor-pointer"
              >
                বুঝেছি
              </button>
            </div>
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  );
};

interface GameMenuModalProps {
  open: boolean;
  roundNumber: number;
  dealerName: string;
  hasHistory: boolean;
  onClose: () => void;
  onOpenHistory: () => void;
  onNextRound: () => void;
  onResetMatch: () => void;
  onReturnTitle: () => void;
}

export const GameMenuModal: React.FC<GameMenuModalProps> = ({
  open,
  roundNumber,
  dealerName,
  hasHistory,
  onClose,
  onOpenHistory,
  onNextRound,
  onResetMatch,
  onReturnTitle,
}) => {
  return (
    <AnimatePresence>
      {open && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/72"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-menu-title"
          onClick={onClose}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.95, y: 8 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.96, y: 6 }}
            transition={{ duration: 0.18 }}
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-xs rounded-2xl bg-[#072618] border border-[#D4AF37]/35 shadow-2xl overflow-hidden"
          >
            <div className="flex items-center justify-between px-5 py-3.5 border-b border-[#D4AF37]/20">
              <div>
                <h2 id="dak-menu-title" className="text-base font-extrabold text-[#F3CE67]">
                  গেম মেনু
                </h2>
                <p className="text-xs text-[#9CC2AE] tabular-nums">
                  রাউন্ড {roundNumber} · বর্তমান ডিলার: {dealerName}
                </p>
              </div>
              <button
                type="button"
                onClick={onClose}
                aria-label="বন্ধ করুন"
                className="w-9 h-9 rounded-lg flex items-center justify-center text-[#C4DDD0] hover:text-white hover:bg-white/10 transition-colors cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <div className="p-4 flex flex-col gap-2.5">
              <button
                type="button"
                onClick={onClose}
                className="dak-gold-button h-11 rounded-xl font-bold text-sm text-[#251503] cursor-pointer"
              >
                খেলায় ফিরুন
              </button>

              {hasHistory && (
                <button
                  type="button"
                  onClick={() => {
                    onClose();
                    onOpenHistory();
                  }}
                  className="h-11 px-4 rounded-xl bg-[#103827] hover:bg-[#164933] border border-[#D4AF37]/30 text-sm font-semibold text-[#F5F2E9] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
                >
                  <History className="w-4 h-4 text-[#F3CE67]" />
                  <span>রাউন্ড ইতিহাস দেখুন</span>
                </button>
              )}

              <button
                type="button"
                onClick={() => {
                  onClose();
                  onNextRound();
                }}
                className="h-11 px-4 rounded-xl bg-[#0F3424] hover:bg-[#164933] border border-white/14 text-sm font-semibold text-[#F5F2E9] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
              >
                <RefreshCw className="w-4 h-4 text-[#F3CE67]" />
                <span>পরবর্তী ডিল (ডিলার ঘোরান)</span>
              </button>

              <button
                type="button"
                onClick={() => {
                  onClose();
                  onResetMatch();
                }}
                className="h-11 px-4 rounded-xl bg-[#0D2F20] hover:bg-[#14402D] border border-white/12 text-sm font-semibold text-[#DCEAE2] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
              >
                <RotateCcw className="w-4 h-4" />
                <span>ম্যাচ রিসেট (স্কোর মুছুন)</span>
              </button>

              <button
                type="button"
                onClick={() => {
                  onClose();
                  onReturnTitle();
                }}
                className="h-11 px-4 rounded-xl bg-transparent hover:bg-white/6 border border-white/10 text-sm font-medium text-[#A8C9B7] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
              >
                <Home className="w-4 h-4" />
                <span>মূল পর্দায় যান</span>
              </button>
            </div>
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  );
};
